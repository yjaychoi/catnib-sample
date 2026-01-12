const { app, BrowserWindow } = require("electron");
const { spawn } = require("child_process");
const crypto = require("crypto");
const path = require("path");
const http = require("http");

const isDev = process.env.NODE_ENV === "development";
let backendProcess = null;
let sharedSecret = null; // Shared secret for backend authentication

/**
 * Generate a cryptographically secure random secret.
 */
function generateSecret() {
  return crypto.randomBytes(32).toString("hex");
}

/**
 * Wait for the backend health endpoint to respond.
 */
async function waitForBackend(url, timeoutMs = 30000, intervalMs = 500) {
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
      console.log("Backend is ready");
      return true;
    } catch {
      await new Promise((r) => setTimeout(r, intervalMs));
    }
  }
  throw new Error("Backend failed to start within timeout");
}

/**
 * Start the backend JAR (production only).
 *
 * Generates a shared secret and passes it to the Java process via stdin.
 * The backend validates this secret in the X-Catnib-Desktop-Auth header.
 */
async function startBackend() {
  if (isDev) {
    // In development, assume backend is started separately
    // For dev mode, we still generate a secret for testing
    sharedSecret = generateSecret();
    console.log("Dev mode: using generated secret for local testing");
    return;
  }

  sharedSecret = generateSecret();
  const jarPath = path.join(__dirname, "..", "resources", "desktop-bundle.jar");
  console.log("Starting backend from:", jarPath);

  backendProcess = spawn("java", ["-jar", jarPath, "--spring.profiles.active=desktop"], {
    stdio: ["pipe", "pipe", "pipe"], // stdin writable for secret negotiation
  });

  // Send the shared secret to the backend via stdin
  // Format: SECRET:<hex-encoded-secret>\n
  backendProcess.stdin.write(`SECRET:${sharedSecret}\n`);
  backendProcess.stdin.end();

  backendProcess.stdout.on("data", (data) => {
    console.log(`[backend] ${data}`);
  });

  backendProcess.stderr.on("data", (data) => {
    console.error(`[backend] ${data}`);
  });

  backendProcess.on("error", (err) => {
    console.error("Failed to start backend:", err);
  });

  backendProcess.on("exit", (code) => {
    console.log(`Backend exited with code ${code}`);
    backendProcess = null;
  });

  // Wait for backend to be ready
  await waitForBackend("http://localhost:8085/actuator/health");
}

/**
 * Stop the backend process.
 */
function stopBackend() {
  if (backendProcess) {
    console.log("Stopping backend...");
    backendProcess.kill("SIGTERM");
    backendProcess = null;
  }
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
    win.loadURL("http://localhost:5173");
    win.webContents.openDevTools({ mode: "detach" });
  } else {
    const indexPath = path.join(__dirname, "..", "dist", "index.html");
    win.loadFile(indexPath);
  }
}

app.whenReady().then(async () => {
  try {
    await startBackend();
    createWindow();
  } catch (err) {
    console.error("Failed to initialize:", err);
    app.quit();
  }
});

app.on("window-all-closed", () => {
  if (process.platform !== "darwin") {
    stopBackend();
    app.quit();
  }
});

app.on("before-quit", () => {
  stopBackend();
});

app.on("activate", () => {
  if (BrowserWindow.getAllWindows().length === 0) {
    createWindow();
  }
});
