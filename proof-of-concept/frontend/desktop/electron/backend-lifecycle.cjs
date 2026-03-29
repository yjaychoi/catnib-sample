const DEFAULT_BACKEND_STARTUP_TIMEOUT_MS = 30_000;
const DEFAULT_BACKEND_RESTART_MAX_ATTEMPTS = 3;
const DEFAULT_BACKEND_RESTART_DELAY_MS = 1_000;

// Temporary Java 25 native-access block. Disable/remove this once sqlite-jdbc and Netty no
// longer require explicit native access for packaged desktop startup.
const JAVA25_NATIVE_ACCESS_FLAG = "--enable-native-access=ALL-UNNAMED";

function buildPackagedBackendJavaArgs(jarPath) {
  return [JAVA25_NATIVE_ACCESS_FLAG, "-jar", jarPath, "--spring.profiles.active=desktop"];
}

function parsePositiveInt(rawValue, fallbackValue) {
  if (rawValue === undefined || rawValue === null || rawValue === "") {
    return fallbackValue;
  }
  if (typeof rawValue !== "string" || !/^[0-9]+$/.test(rawValue)) {
    return fallbackValue;
  }
  const parsed = Number.parseInt(rawValue, 10);
  if (!Number.isFinite(parsed) || parsed <= 0) {
    return fallbackValue;
  }
  return parsed;
}

function readBackendLifecycleConfig(env = process.env) {
  return {
    startupTimeoutMs: parsePositiveInt(
      env.CATNIB_BACKEND_STARTUP_TIMEOUT_MS,
      DEFAULT_BACKEND_STARTUP_TIMEOUT_MS
    ),
    restartMaxAttempts: parsePositiveInt(
      env.CATNIB_BACKEND_RESTART_MAX_ATTEMPTS,
      DEFAULT_BACKEND_RESTART_MAX_ATTEMPTS
    ),
    restartDelayMs: parsePositiveInt(
      env.CATNIB_BACKEND_RESTART_DELAY_MS,
      DEFAULT_BACKEND_RESTART_DELAY_MS
    ),
  };
}

function classifyBackendExit({ code, signal, shutdownIntent }) {
  if (code === 0) {
    return "INTENTIONAL";
  }
  if (code === null || code === undefined) {
    return shutdownIntent ? "INTENTIONAL" : "UNEXPECTED";
  }
  return "UNEXPECTED";
}

function consumeRetryBudget(currentAttempts, maxAttempts) {
  const nextAttempts = currentAttempts + 1;
  const shouldRetry = nextAttempts <= maxAttempts;
  return {
    nextAttempts,
    shouldRetry,
    exhausted: !shouldRetry,
  };
}

function createLineBufferedProcessor(onLine) {
  let buffer = "";

  function flushCompleteLines() {
    let newlineIndex = buffer.indexOf("\n");
    while (newlineIndex !== -1) {
      let line = buffer.slice(0, newlineIndex);
      if (line.endsWith("\r")) {
        line = line.slice(0, -1);
      }
      onLine(line);
      buffer = buffer.slice(newlineIndex + 1);
      newlineIndex = buffer.indexOf("\n");
    }
  }

  return {
    pushChunk(chunk) {
      buffer += Buffer.isBuffer(chunk) ? chunk.toString("utf8") : String(chunk);
      flushCompleteLines();
    },
    flushRemainder() {
      if (buffer.length === 0) {
        return;
      }
      let line = buffer;
      if (line.endsWith("\r")) {
        line = line.slice(0, -1);
      }
      onLine(line);
      buffer = "";
    },
  };
}

function isReadySignalLine(line) {
  return line === "READY";
}

function waitForStartupReadiness({ healthPromise, readyPromise, timeoutMs }) {
  return new Promise((resolve, reject) => {
    const timeout = setTimeout(() => {
      reject(new Error(`Backend failed to start within ${timeoutMs}ms`));
    }, timeoutMs);

    Promise.all([healthPromise, readyPromise]).then(
      () => {
        clearTimeout(timeout);
        resolve();
      },
      (error) => {
        clearTimeout(timeout);
        reject(error);
      }
    );
  });
}

module.exports = {
  DEFAULT_BACKEND_STARTUP_TIMEOUT_MS,
  DEFAULT_BACKEND_RESTART_MAX_ATTEMPTS,
  DEFAULT_BACKEND_RESTART_DELAY_MS,
  JAVA25_NATIVE_ACCESS_FLAG,
  buildPackagedBackendJavaArgs,
  createLineBufferedProcessor,
  isReadySignalLine,
  parsePositiveInt,
  readBackendLifecycleConfig,
  classifyBackendExit,
  consumeRetryBudget,
  waitForStartupReadiness,
};
