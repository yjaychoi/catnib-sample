const test = require("node:test");
const assert = require("node:assert/strict");
const {
  createLineBufferedProcessor,
  isReadySignalLine,
  waitForStartupReadiness,
} = require("./backend-lifecycle.cjs");

test("createLineBufferedProcessor reassembles split stdout lines", () => {
  const lines = [];
  const processor = createLineBufferedProcessor((line) => {
    lines.push(line);
  });

  processor.pushChunk("REA");
  processor.pushChunk("DY\nbackend started\n");
  processor.flushRemainder();

  assert.deepEqual(lines, ["READY", "backend started"]);
});

test("isReadySignalLine matches only the exact READY line", () => {
  assert.equal(isReadySignalLine("READY"), true);
  assert.equal(isReadySignalLine(" READY"), false);
  assert.equal(isReadySignalLine("READY "), false);
  assert.equal(isReadySignalLine("[backend] READY"), false);
  assert.equal(isReadySignalLine("READY!"), false);
});

test("unrelated stdout lines do not satisfy the READY signal", () => {
  let readySeen = false;
  const processor = createLineBufferedProcessor((line) => {
    if (isReadySignalLine(line)) {
      readySeen = true;
    }
  });

  processor.pushChunk("Started DesktopBundleApplication\n");
  processor.pushChunk("Desktop bundle started, waiting for secret from Electron\n");
  processor.flushRemainder();

  assert.equal(readySeen, false);

  processor.pushChunk("READY\n");
  assert.equal(readySeen, true);
});

test("waitForStartupReadiness resolves only when health and READY are both satisfied", async () => {
  await assert.doesNotReject(
    waitForStartupReadiness({
      healthPromise: Promise.resolve(),
      readyPromise: Promise.resolve(),
      timeoutMs: 50,
    })
  );
});

test("waitForStartupReadiness times out when health succeeds without READY", async () => {
  await assert.rejects(
    waitForStartupReadiness({
      healthPromise: Promise.resolve(),
      readyPromise: new Promise(() => {}),
      timeoutMs: 10,
    }),
    /Backend failed to start within 10ms/
  );
});
