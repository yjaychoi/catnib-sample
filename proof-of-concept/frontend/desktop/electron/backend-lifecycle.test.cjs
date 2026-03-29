const test = require("node:test");
const assert = require("node:assert/strict");
const {
  DEFAULT_BACKEND_STARTUP_TIMEOUT_MS,
  DEFAULT_BACKEND_RESTART_MAX_ATTEMPTS,
  DEFAULT_BACKEND_RESTART_DELAY_MS,
  JAVA25_NATIVE_ACCESS_FLAG,
  buildPackagedBackendJavaArgs,
  classifyBackendExit,
  consumeRetryBudget,
  parsePositiveInt,
  readBackendLifecycleConfig,
} = require("./backend-lifecycle.cjs");

test("parsePositiveInt returns fallback for empty and invalid values", () => {
  assert.equal(parsePositiveInt(undefined, 42), 42);
  assert.equal(parsePositiveInt("", 42), 42);
  assert.equal(parsePositiveInt("abc", 42), 42);
  assert.equal(parsePositiveInt("10ms", 42), 42);
  assert.equal(parsePositiveInt("1.5", 42), 42);
  assert.equal(parsePositiveInt("-1", 42), 42);
  assert.equal(parsePositiveInt("0", 42), 42);
});

test("parsePositiveInt accepts valid positive integers", () => {
  assert.equal(parsePositiveInt("1", 42), 1);
  assert.equal(parsePositiveInt("30000", 42), 30000);
});

test("readBackendLifecycleConfig applies defaults when env vars are missing", () => {
  const config = readBackendLifecycleConfig({});
  assert.deepEqual(config, {
    startupTimeoutMs: DEFAULT_BACKEND_STARTUP_TIMEOUT_MS,
    restartMaxAttempts: DEFAULT_BACKEND_RESTART_MAX_ATTEMPTS,
    restartDelayMs: DEFAULT_BACKEND_RESTART_DELAY_MS,
  });
});

test("readBackendLifecycleConfig applies validated env overrides", () => {
  const config = readBackendLifecycleConfig({
    CATNIB_BACKEND_STARTUP_TIMEOUT_MS: "45000",
    CATNIB_BACKEND_RESTART_MAX_ATTEMPTS: "5",
    CATNIB_BACKEND_RESTART_DELAY_MS: "2500",
  });
  assert.deepEqual(config, {
    startupTimeoutMs: 45000,
    restartMaxAttempts: 5,
    restartDelayMs: 2500,
  });
});

test("classifyBackendExit handles intentional and unexpected exits", () => {
  assert.equal(
    classifyBackendExit({ code: 0, signal: null, shutdownIntent: false }),
    "INTENTIONAL"
  );
  assert.equal(
    classifyBackendExit({ code: null, signal: "SIGTERM", shutdownIntent: true }),
    "INTENTIONAL"
  );
  assert.equal(classifyBackendExit({ code: 1, signal: null, shutdownIntent: false }), "UNEXPECTED");
  assert.equal(
    classifyBackendExit({ code: null, signal: "SIGKILL", shutdownIntent: false }),
    "UNEXPECTED"
  );
});

test("consumeRetryBudget increments attempts and signals exhaustion", () => {
  let attempts = 0;
  let decision = consumeRetryBudget(attempts, 2);
  attempts = decision.nextAttempts;
  assert.equal(decision.shouldRetry, true);
  assert.equal(attempts, 1);

  decision = consumeRetryBudget(attempts, 2);
  attempts = decision.nextAttempts;
  assert.equal(decision.shouldRetry, true);
  assert.equal(attempts, 2);

  decision = consumeRetryBudget(attempts, 2);
  attempts = decision.nextAttempts;
  assert.equal(decision.shouldRetry, false);
  assert.equal(decision.exhausted, true);
  assert.equal(attempts, 3);
});

// Temporary Java 25 native-access coverage block. Disable/remove this once sqlite-jdbc and Netty
// no longer require explicit native access for packaged desktop startup.
test("buildPackagedBackendJavaArgs includes the Java 25 native-access flag", () => {
  const args = buildPackagedBackendJavaArgs("/tmp/desktop-bundle.jar");

  assert.deepEqual(args, [
    JAVA25_NATIVE_ACCESS_FLAG,
    "-jar",
    "/tmp/desktop-bundle.jar",
    "--spring.profiles.active=desktop",
  ]);
});
