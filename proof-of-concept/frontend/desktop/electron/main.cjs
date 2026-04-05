const { app, BrowserWindow, dialog, session } = require("electron");
const { spawn } = require("child_process");
const crypto = require("crypto");
const path = require("path");
const http = require("http");
const {
  buildPackagedBackendJavaArgs,
  classifyBackendExit,
  consumeRetryBudget,
  createLineBufferedProcessor,
  isReadySignalLine,
  readBackendLifecycleConfig,
  waitForStartupReadiness,
} = require("./backend-lifecycle.cjs");

const isDev = process.env.NODE_ENV === "development";
const lifecycleConfig = readBackendLifecycleConfig(process.env);
const STRICT_LOCAL_DEV_SECRET_PATTERN = /^[0-9a-f]{64}$/;
const DEV_RENDERER_URL = process.env.CATNIB_DESKTOP_RENDERER_URL || "http://127.0.0.1:5174";

let backendProcess = null;
let sharedSecret = null;
let shutdownIntent = false;
let restartInProgress = false;
let failedStartAttempts = 0;

function generateSecret() {
  return crypto.randomBytes(32).toString("hex");
}

function configuredStrictLocalDevSecret() {
  const secret = process.env.CATNIB_DESKTOP_SHARED_SECRET;
  if (!secret) {
    return null;
  }
  if (!STRICT_LOCAL_DEV_SECRET_PATTERN.test(secret)) {
    throw new Error("CATNIB_DESKTOP_SHARED_SECRET must be exactly 64 lowercase hex characters");
  }
  return secret;
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function waitForBackend(url, timeoutMs, intervalMs = 500) {
  const start = Date.now();
  while (Date.now() - start < timeoutMs) {
    try {
      await new Promise((resolve, reject) => {
        const req = http.get(url, (res) => {
          if (res.statusCode === 200) {
            resolve();
          } else {
            reject(new Error(`Status: ${res.statusCode}`));
          }
        });
        req.on("error", reject);
        req.setTimeout(intervalMs, () => {
          req.destroy();
          reject(new Error("timeout"));
        });
      });
      console.log("Backend health endpoint is ready");
      return;
    } catch {
      await sleep(intervalMs);
    }
  }
  throw new Error(`Backend failed to start within ${timeoutMs}ms`);
}

function terminateBackendProcess(child) {
  if (!child || child.killed) {
    return;
  }
  try {
    child.kill("SIGTERM");
  } catch (error) {
    console.error("Failed to terminate backend process:", error);
  }
}

function spawnBackendProcess() {
  const jarPath = path.join(__dirname, "..", "resources", "desktop-bundle.jar");
  console.log("Starting backend from:", jarPath);

  // Temporary Java 25 native-access launch path. Disable/remove this once sqlite-jdbc and Netty
  // no longer require explicit native access for packaged desktop startup.
  const child = spawn("java", buildPackagedBackendJavaArgs(jarPath), {
    stdio: ["pipe", "pipe", "pipe"],
  });

  const readyPromise = attachBackendStdout(child);

  child.stderr.on("data", (data) => {
    console.error(`[backend] ${data}`);
  });

  child.stdin.write(`SECRET:${sharedSecret}\n`);
  child.stdin.end();

  return { child, readyPromise };
}

function attachRuntimeLifecycleHandlers(child) {
  child.once("error", (error) => {
    console.error("Backend process error:", error);
  });

  child.once("exit", (code, signal) => {
    if (backendProcess === child) {
      backendProcess = null;
    }

    const classification = classifyBackendExit({
      code,
      signal,
      shutdownIntent,
    });
    console.log(
      `Backend exited (code=${code ?? "null"}, signal=${signal ?? "none"}, classification=${classification})`
    );

    if (classification === "UNEXPECTED") {
      void restartBackendAfterUnexpectedExit(code, signal);
    }
  });
}

async function startBackendOnce() {
  const { child, readyPromise } = spawnBackendProcess();
  backendProcess = child;

  let cleanupStartupWatchers = () => {};
  const startupLifecycle = new Promise((_, reject) => {
    const onExit = (code, signal) => {
      reject(
        new Error(
          `Backend exited before becoming healthy (code=${code ?? "null"}, signal=${signal ?? "none"})`
        )
      );
    };
    const onError = (error) => {
      reject(new Error(`Backend process error during startup: ${error.message}`));
    };

    child.once("exit", onExit);
    child.once("error", onError);
    cleanupStartupWatchers = () => {
      child.off("exit", onExit);
      child.off("error", onError);
    };
  });

  try {
    await Promise.race([
      waitForStartupReadiness({
        healthPromise: waitForBackend(
          "http://localhost:8085/actuator/health",
          lifecycleConfig.startupTimeoutMs
        ),
        readyPromise,
        timeoutMs: lifecycleConfig.startupTimeoutMs,
      }),
      startupLifecycle,
    ]);

    console.log("Backend authenticated-ready");
    cleanupStartupWatchers();
    attachRuntimeLifecycleHandlers(child);
  } catch (error) {
    cleanupStartupWatchers();
    if (backendProcess === child) {
      terminateBackendProcess(child);
      backendProcess = null;
    }
    throw error;
  }
}

async function startBackendWithRetry(reason) {
  while (!shutdownIntent) {
    try {
      await startBackendOnce();
      failedStartAttempts = 0;
      return;
    } catch (error) {
      const budget = consumeRetryBudget(failedStartAttempts, lifecycleConfig.restartMaxAttempts);
      failedStartAttempts = budget.nextAttempts;

      if (!budget.shouldRetry || shutdownIntent) {
        throw new Error(
          `Backend ${reason} failed after ${failedStartAttempts} attempt(s): ${error.message}`
        );
      }

      console.warn(
        `Backend ${reason} failed (${error.message}). Retrying ${failedStartAttempts}/${lifecycleConfig.restartMaxAttempts} in ${lifecycleConfig.restartDelayMs}ms`
      );
      await sleep(lifecycleConfig.restartDelayMs);
    }
  }

  throw new Error(`Backend ${reason} aborted due to shutdown intent`);
}

async function restartBackendAfterUnexpectedExit(code, signal) {
  if (isDev || shutdownIntent || restartInProgress) {
    return;
  }

  restartInProgress = true;
  try {
    console.warn(
      `Unexpected backend exit detected (code=${code ?? "null"}, signal=${signal ?? "none"}). Restarting...`
    );
    await sleep(lifecycleConfig.restartDelayMs);
    await startBackendWithRetry("restart");
  } catch (error) {
    showFatalBackendError("The backend process crashed and could not be restarted.", error);
  } finally {
    restartInProgress = false;
  }
}

function showFatalBackendError(message, error) {
  const detail =
    error instanceof Error ? error.message : typeof error === "string" ? error : "Unknown error";

  console.error(`${message} ${detail}`);
  if (app.isReady()) {
    dialog.showErrorBox("Backend Error", `${message}\n\n${detail}`);
  }

  shutdownIntent = true;
  app.quit();
}

async function startBackend() {
  if (isDev) {
    sharedSecret = configuredStrictLocalDevSecret() ?? generateSecret();
    if (process.env.CATNIB_DESKTOP_SHARED_SECRET) {
      console.log("Dev mode: using configured strict local-dev desktop secret");
    } else {
      console.log("Dev mode: using generated secret for local testing");
    }
    return;
  }

  sharedSecret = generateSecret();
  console.log(
    `Backend lifecycle: startupTimeoutMs=${lifecycleConfig.startupTimeoutMs}, restartMaxAttempts=${lifecycleConfig.restartMaxAttempts}, restartDelayMs=${lifecycleConfig.restartDelayMs}`
  );
  await startBackendWithRetry("startup");
}

function stopBackend() {
  if (!backendProcess) {
    return;
  }
  console.log("Stopping backend...");
  shutdownIntent = true;
  terminateBackendProcess(backendProcess);
  backendProcess = null;
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1280,
    height: 800,
    webPreferences: {
      contextIsolation: true,
    },
  });

  if (isDev) {
    win.loadURL(DEV_RENDERER_URL);
    win.webContents.openDevTools({ mode: "detach" });
  } else {
    const indexPath = path.join(__dirname, "..", "dist", "index.html");
    win.loadFile(indexPath);
  }
}

function attachBackendStdout(child) {
  let readySeen = false;
  let resolveReady;
  const readyPromise = new Promise((resolve) => {
    resolveReady = resolve;
  });
  const processor = createLineBufferedProcessor((line) => {
    console.log(`[backend] ${line}`);
    if (!readySeen && isReadySignalLine(line)) {
      readySeen = true;
      resolveReady();
    }
  });

  child.stdout.on("data", (data) => {
    processor.pushChunk(data);
  });
  child.stdout.on("end", () => {
    processor.flushRemainder();
  });

  return readyPromise;
}

function installDesktopAuthHeaderInjection() {
  if (!sharedSecret) {
    return;
  }

  session.defaultSession.webRequest.onBeforeSendHeaders(
    {
      urls: [
        "http://localhost:8085/*",
        "ws://localhost:8085/*",
        "http://127.0.0.1:8085/*",
        "ws://127.0.0.1:8085/*",
      ],
    },
    (details, callback) => {
      callback({
        requestHeaders: {
          ...details.requestHeaders,
          "X-Catnib-Desktop-Auth": sharedSecret,
        },
      });
    }
  );
}

app.whenReady().then(async () => {
  try {
    await startBackend();
    installDesktopAuthHeaderInjection();
    createWindow();
  } catch (error) {
    showFatalBackendError("Failed to initialize backend.", error);
  }
});

app.on("window-all-closed", () => {
  if (process.platform !== "darwin") {
    stopBackend();
    app.quit();
  }
});

app.on("before-quit", () => {
  shutdownIntent = true;
  stopBackend();
});

app.on("activate", () => {
  if (BrowserWindow.getAllWindows().length === 0) {
    createWindow();
  }
});
