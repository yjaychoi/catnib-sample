const DEFAULT_BACKEND_STARTUP_TIMEOUT_MS = 30_000;
const DEFAULT_BACKEND_RESTART_MAX_ATTEMPTS = 3;
const DEFAULT_BACKEND_RESTART_DELAY_MS = 1_000;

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

module.exports = {
  DEFAULT_BACKEND_STARTUP_TIMEOUT_MS,
  DEFAULT_BACKEND_RESTART_MAX_ATTEMPTS,
  DEFAULT_BACKEND_RESTART_DELAY_MS,
  parsePositiveInt,
  readBackendLifecycleConfig,
  classifyBackendExit,
  consumeRetryBudget,
};
