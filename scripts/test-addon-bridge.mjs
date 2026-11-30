import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import test from "node:test";
import vm from "node:vm";

const validatorPath = new URL(
  "../app/src/main/assets/extensions/addon-bridge/payload-validation.js",
  import.meta.url,
);
const validatorSource = readFileSync(fileURLToPath(validatorPath), "utf8");

const manifestPath = new URL(
  "../app/src/main/assets/extensions/addon-bridge/manifest.json",
  import.meta.url,
);
const manifest = JSON.parse(readFileSync(fileURLToPath(manifestPath), "utf8"));

test("manifest has the exact built-in identity, permissions and game route", () => {
  assert.equal(manifest.manifest_version, 2);
  assert.equal(manifest.version, "0.5.2");
  assert.equal(manifest.browser_specific_settings.gecko.id, "lasthaven-addon-bridge@neonyne");
  assert.deepEqual(manifest.background, {
    scripts: ["background.js"],
    persistent: true,
  });
  assert.deepEqual(manifest.permissions, ["geckoViewAddons", "nativeMessaging"]);
  assert.deepEqual(manifest.content_scripts, [
    {
      matches: [
        "https://lasthavens.com/play",
        "https://lasthavens.com/play/",
        "https://alt.lasthavens.com/play",
        "https://alt.lasthavens.com/play/",
      ],
      js: ["payload-validation.js", "bridge.js"],
      run_at: "document_start",
      all_frames: false,
      match_about_blank: false,
    },
    {
      matches: [
        "https://lasthavens.com/play",
        "https://lasthavens.com/play/",
        "https://alt.lasthavens.com/play",
        "https://alt.lasthavens.com/play/",
      ],
      js: ["xhr-overlay.js"],
      run_at: "document_start",
      all_frames: false,
      match_about_blank: false,
      world: "MAIN",
    },
    {
      matches: [
        "https://lasthavens.com/play",
        "https://lasthavens.com/play/",
        "https://alt.lasthavens.com/play",
        "https://alt.lasthavens.com/play/",
      ],
      js: ["worker-overlay.js"],
      run_at: "document_start",
      all_frames: false,
      match_about_blank: false,
      world: "MAIN",
    },
    {
      matches: [
        "https://lasthavens.com/play",
        "https://lasthavens.com/play/",
        "https://alt.lasthavens.com/play",
        "https://alt.lasthavens.com/play/",
      ],
      js: ["addon-bootstrap.js"],
      run_at: "document_start",
      all_frames: false,
      match_about_blank: false,
      world: "MAIN",
    },
  ]);
  assert.equal(JSON.stringify(manifest).includes("<all_urls>"), false);
});

function loadCore() {
  const context = vm.createContext({});
  vm.runInContext(validatorSource, context, { filename: "payload-validation.js" });
  return context.__LHAddonRuntimeCore;
}

test("path validator rejects DEL and C1 control characters like the native gate", () => {
  const core = loadCore();
  // The native AddonArchive path gate rejects these ranges (issue parity); the page-side
  // validators must keep rejecting them so a mismatch can never fail the whole bundle fetch.
  for (const codePoint of [0x7f, 0x80, 0x85, 0x9f]) {
    const path = `na${String.fromCharCode(codePoint)}me.lua`;
    assert.equal(core.isSafeRelativePath(path), false, `U+${codePoint.toString(16)}`);
  }
  assert.equal(core.isSafeRelativePath("Sample/main.lua"), true);
});

function makeAddon(folder = "UnitFrame", files = {}) {
  return {
    folder,
    files: Object.assign(Object.create(null), files),
  };
}

function makePayload(addons = [makeAddon("UnitFrame", { "UnitFrame.toc": "dG9j" })]) {
  return {
    revision: "a".repeat(64),
    addons,
  };
}

test("accepts empty and valid ZIP 0.5.1 payloads", () => {
  const core = loadCore();
  assert.equal(core.validatePayload(makePayload([])), true);
  assert.equal(core.validatePayload(makePayload()), true);
});

test("rejects malformed payload shapes, revisions and missing TOCs", () => {
  const core = loadCore();
  assert.equal(core.validatePayload({ revision: "short", addons: [] }), false);
  assert.equal(core.validatePayload({ revision: "a".repeat(64), addons: [], extra: true }), false);
  assert.equal(core.validatePayload(makePayload([makeAddon()])), false);
  assert.equal(
    core.validatePayload(makePayload([makeAddon("Blizzard_Unit", { "Blizzard_Unit.toc": "" })])),
    false,
  );
});

test("rejects unsafe and case-colliding folders and paths", () => {
  const core = loadCore();
  for (const path of ["../escape.lua", "/absolute.lua", "a\\b.lua", "a:b.lua", "a//b.lua"]) {
    assert.equal(
      core.validatePayload(
        makePayload([makeAddon("UnitFrame", { "UnitFrame.toc": "", [path]: "" })]),
      ),
      false,
      path,
    );
  }

  assert.equal(
    core.validatePayload(
      makePayload([
        makeAddon("UnitFrame", { "UnitFrame.toc": "" }),
        makeAddon("unitframe", { "unitframe.toc": "" }),
      ]),
    ),
    false,
  );
  assert.equal(
    core.validatePayload(
      makePayload([
        makeAddon("UnitFrame", {
          "UnitFrame.toc": "",
          "Data.bin": "",
          "data.bin": "",
        }),
      ]),
    ),
    false,
  );
});

test("rejects invalid base64 and files above the per-file limit", () => {
  const core = loadCore();
  assert.equal(
    core.validatePayload(makePayload([makeAddon("UnitFrame", { "UnitFrame.toc": "not-base64!" })])),
    false,
  );

  const oversized = Buffer.alloc(8 * 1024 * 1024 + 1).toString("base64");
  assert.equal(
    core.validatePayload(
      makePayload([makeAddon("UnitFrame", { "UnitFrame.toc": "", "large.bin": oversized })]),
    ),
    false,
  );
});

test("enforces aggregate byte, file-count and addon-count bounds", () => {
  const core = loadCore();
  const eightMiB = Buffer.alloc(8 * 1024 * 1024).toString("base64");
  const aggregate = makePayload([
    makeAddon("UnitFrame", {
      "UnitFrame.toc": "",
      "first.bin": eightMiB,
      "second.bin": eightMiB,
      "third.bin": "AA==",
    }),
  ]);
  assert.equal(core.validatePayload(aggregate), false);

  const manyFiles = Object.create(null);
  manyFiles["UnitFrame.toc"] = "";
  for (let index = 0; index < 1024; index += 1) {
    manyFiles["file-" + index + ".bin"] = "";
  }
  assert.equal(core.validatePayload(makePayload([makeAddon("UnitFrame", manyFiles)])), false);

  const manyAddons = [];
  for (let index = 0; index < 129; index += 1) {
    const folder = "Addon" + index;
    manyAddons.push(makeAddon(folder, { [folder + ".toc"]: "" }));
  }
  assert.equal(core.validatePayload(makePayload(manyAddons)), false);
});

test("deep-freezes the payload and nested addon file maps", () => {
  const core = loadCore();
  const payload = makePayload();
  core.deepFreeze(payload);
  assert.equal(Object.isFrozen(payload), true);
  assert.equal(Object.isFrozen(payload.addons), true);
  assert.equal(Object.isFrozen(payload.addons[0]), true);
  assert.equal(Object.isFrozen(payload.addons[0].files), true);
});

const bridgeSourcePath = new URL(
  "../app/src/main/assets/extensions/addon-bridge/bridge.js",
  import.meta.url,
);
const bridgeSource = readFileSync(fileURLToPath(bridgeSourcePath), "utf8");

test("the page bundle getter clones once per revision and publishes a revision getter", () => {
  assert.equal(bridgeSource.includes("pageBundleClone"), true);
  assert.equal(
    bridgeSource.includes("pageBundleClone = deepFreezePageClone(cloneInto(currentBundle, targetWindow))"),
    true,
    "getBundle must reuse one cached page-realm clone per revision",
  );
  assert.equal(
    bridgeSource.includes("pageBundleClone = null;\n        ready = true;"),
    true,
    "a freshly fetched bundle revision must invalidate the cached clone",
  );
  assert.equal(
    bridgeSource.includes("getRevision: exportFunction("),
    true,
    "the page bridge must expose a cheap revision getter for readiness checks",
  );
});

test("the page-realm cached clone is recursively frozen after structured cloning", () => {
  assert.equal(bridgeSource.includes("function deepFreezePageClone(value, seen)"), true);
  assert.equal(
    bridgeSource.includes("pageBundleClone = deepFreezePageClone(cloneInto(currentBundle, targetWindow))"),
    true,
    "structured-clone descriptors must be re-frozen before exposing the cached object",
  );
});

test("the overlay checks the bridge revision before cloning the payload", () => {
  const overlayPath = new URL(
    "../app/src/main/assets/extensions/addon-bridge/xhr-overlay.js",
    import.meta.url,
  );
  const overlaySource = readFileSync(fileURLToPath(overlayPath), "utf8");
  assert.equal(
    overlaySource.includes("bridge.getRevision()"),
    true,
    "readiness checks must consult the cheap revision getter first",
  );
});

const backgroundSource = readFileSync(new URL(
  "../app/src/main/assets/extensions/addon-bridge/background.js", import.meta.url
), "utf8");

function setupPageErrorRelay() {
  const posted = [];
  let relay;
  const port = {
    onMessage: { addListener() {} },
    onDisconnect: { addListener() {} },
    postMessage(message) { posted.push(JSON.parse(JSON.stringify(message))); },
  };
  const sender = { id: "extension", frameId: 0, url: "https://lasthavens.com/play" };
  vm.runInNewContext(backgroundSource, {
    URL, setTimeout: () => 0, clearTimeout() {},
    browser: { runtime: { id: sender.id, connectNative: () => port,
      onMessage: { addListener(fn) { relay = fn; } } } },
  });
  const listeners = {};
  const page = { addEventListener(type, fn) { listeners[type] = fn; } };
  vm.runInNewContext(bridgeSource, {
    URL, window: page, location: { href: sender.url },
    __LHAddonRuntimeCore: { validatePayload() {} },
    browser: { runtime: { sendMessage(message) {
      relay(message, sender);
      return Promise.resolve();
    } } },
  });
  posted.length = 0;
  return { posted, listeners, relay, sender };
}

test("trusted Gecko error stacks are reduced to four sanitized allowlisted frames", () => {
  const relay = setupPageErrorRelay();
  const event = {
    isTrusted: true,
    message: "TypeError: private message token=secret",
    filename: "https://user:password@host/game.js?token=secret",
    lineno: 19,
    colno: 1000000,
    error: {
      stack: [
        "run@https://user:password@host/main.js?token=secret:1:25803",
        "@https://host/vendor.js:198:18",
        "helper@https://host/index.js:2:3",
        "helper@moz-extension://extension/bridge.js:4:5",
        "later@https://host/game.js:5:6",
      ].join("\n"),
    },
  };

  relay.listeners.error(event);
  relay.listeners.error(event);

  assert.deepEqual(relay.posted, [
    {
      type: "pageError",
      kind: "typeerror",
      frames: [
        { file: "main.js", line: 1, column: 25803 },
        { file: "unknown", line: 198, column: 18 },
        { file: "index.js", line: 2, column: 3 },
        { file: "unknown", line: 4, column: 5 },
      ],
    },
  ]);
  const serialized = JSON.stringify(relay.posted);
  for (const secret of ["https://", "moz-extension://", "password", "token", "secret", "private", "@"]) {
    assert.equal(serialized.includes(secret), false, secret);
  }
});

test("missing, malformed, oversized and cross-realm stacks remain bounded", () => {
  const relay = setupPageErrorRelay();
  const base = {
    isTrusted: true,
    message: "ReferenceError: private message",
    filename: "https://host/game.js?token=secret",
    lineno: 198,
    colno: 18,
  };

  relay.listeners.error({ ...base, error: null });
  assert.deepEqual(relay.posted.pop(), {
    type: "startupDiagnostic",
    detail: "uncaught referenceerror game.js 198:18",
  });

  relay.listeners.error({
    ...base,
    lineno: 199,
    colno: 19,
    error: { stack: "not a Gecko stack frame" },
  });
  assert.deepEqual(relay.posted.pop(), {
    type: "startupDiagnostic",
    detail: "uncaught referenceerror game.js 199:19",
  });

  relay.listeners.error({
    ...base,
    error: { wrappedJSObject: { stack: "@https://host/index.js:7:9" } },
  });
  assert.deepEqual(relay.posted.pop(), {
    type: "pageError",
    kind: "referenceerror",
    frames: [{ file: "index.js", line: 7, column: 9 }],
  });

  relay.listeners.error({
    ...base,
    lineno: 200,
    colno: 20,
    error: { stack: "x".repeat(2050) + "\nframe@https://host/main.js:1:2" },
  });
  assert.deepEqual(relay.posted.pop(), {
    type: "startupDiagnostic",
    detail: "uncaught referenceerror game.js 200:20",
  });

  const manyFrames = Array.from({ length: 5 }, (_, index) =>
    "fn@https://host/main.js:" + (index + 1) + ":1"
  ).join("\n");
  relay.listeners.error({ ...base, error: { stack: manyFrames } });
  const bounded = relay.posted.pop();
  assert.equal(bounded.type, "pageError");
  assert.equal(bounded.frames.length, 4);
  assert.deepEqual(bounded.frames.map((frame) => frame.line), [1, 2, 3, 4]);
});

test("background rejects page error messages with extra fields or unsafe frames", () => {
  const relay = setupPageErrorRelay();
  const safe = { file: "main.js", line: 1, column: 2 };
  relay.relay({ type: "pageError", kind: "typeerror", frames: [safe], extra: "secret" }, relay.sender);
  relay.relay({
    type: "pageError",
    kind: "typeerror",
    frames: [{ file: "https://host/main.js", line: 1, column: 2 }],
  }, relay.sender);
  relay.relay({
    type: "pageError",
    kind: "typeerror",
    frames: Array.from({ length: 5 }, () => safe),
  }, relay.sender);
  relay.relay({ type: "pageError", kind: "unknown", frames: [safe] }, relay.sender);
  assert.deepEqual(relay.posted, []);
});

test("game window errors reach the native port with only bounded diagnostic fields", () => {
  const posted = [];
  let relay;
  const port = {
    onMessage: { addListener() {} },
    onDisconnect: { addListener() {} },
    postMessage(message) { posted.push(JSON.parse(JSON.stringify(message))); },
  };
  const sender = { id: "extension", frameId: 0, url: "https://lasthavens.com/play" };
  vm.runInNewContext(backgroundSource, {
    URL, setTimeout: () => 0, clearTimeout() {},
    browser: { runtime: { id: sender.id, connectNative: () => port,
      onMessage: { addListener(fn) { relay = fn; } } } },
  });
  const listeners = {};
  const page = { addEventListener(type, fn) { listeners[type] = fn; } };
  let offline = false;
  vm.runInNewContext(bridgeSource, {
    URL, window: page, location: { href: sender.url }, __LHAddonRuntimeCore: { validatePayload() {} },
    browser: { runtime: { sendMessage(message) {
      if (offline) throw Error("unavailable");
      relay(message, sender);
      return Promise.resolve();
    } } },
  });
  posted.length = 0;
  const error = { isTrusted: true, message: "TypeError: Cookie: private addon contents",
    filename: "https://user:password@host/game.js?token=secret", lineno: 19, colno: 1000000 };
  listeners.error(error);
  listeners.error(error);
  listeners.unhandledrejection({ isTrusted: true, reason: { body: "private payload" } });
  relay({ type: "startupDiagnostic", detail: "unhandled rejection", token: "secret" }, sender);
  relay({ type: "startupDiagnostic", detail: "unhandled rejection" }, { ...sender, frameId: 1 });
  relay({ type: "startupDiagnostic", detail: "uncaught error secret.js 1:1" }, sender);
  assert.deepEqual(posted, [
    { type: "startupDiagnostic", detail: "uncaught typeerror game.js 19:0" },
    { type: "startupDiagnostic", detail: "unhandled rejection" },
  ]);
  offline = true;
  listeners.error({ ...error, lineno: 20 });
});

test("diagnostic delivery failure leaves ordinary bundle startup operational", async () => {
  const listeners = {};
  const page = { addEventListener(type, fn) { listeners[type] = fn; } };
  const context = vm.createContext({
    URL, window: page, location: { href: "https://lasthavens.com/play" },
    cloneInto: (value) => value, exportFunction: (fn) => fn,
    browser: { runtime: { async sendMessage({ type }) {
      if (type === "startupDiagnostic") throw Error("unavailable");
      if (type === "getBundleInfo") {
        listeners.error({ isTrusted: true, message: "uncaught exception: [object ErrorEvent]" });
        return { type: "bundleInfo", revision: "a".repeat(64), sourceRevision: "r",
          addons: [], fileCount: 0, totalBytes: 0, pageCount: 0, pageSize: 32, chunkBytes: 32768 };
      }
      return { type: "bootstrapPlan", revision: "a".repeat(64), sourceRevision: "r",
        addons: [], blocked: [] };
    } } },
  });
  vm.runInContext(validatorSource, context);
  vm.runInContext(bridgeSource, context);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(page.__LASTHAVEN_ADDON_BRIDGE__.getState().ready, true);
  assert.equal(page.__LASTHAVEN_ADDON_BRIDGE__.getState().error, null);
  assert.equal(page.__LASTHAVEN_ADDON_BRIDGE__.getRevision(), "a".repeat(64));
});

function setupWorkerDiagnosticsRelay(pageWindow) {
  const posted = [];
  let portListener;
  let backgroundContentListener = () => undefined;
  let bridgeDiagListener = () => undefined;
  const port = {
    onMessage: { addListener(fn) { portListener = fn; } },
    onDisconnect: { addListener() {} },
    postMessage(message) { posted.push(JSON.parse(JSON.stringify(message))); },
  };
  const sender = { id: "extension", frameId: 0, url: "https://lasthavens.com/play", tab: { id: 7 } };
  const sentToTab = [];
  vm.runInNewContext(backgroundSource, {
    URL, setTimeout: () => 0, clearTimeout() {},
    browser: {
      runtime: {
        id: sender.id,
        connectNative: () => port,
        onMessage: { addListener(fn) { backgroundContentListener = fn; } },
      },
      tabs: {
        sendMessage(tabId, message) {
          sentToTab.push({ tabId: tabId, message: JSON.parse(JSON.stringify(message)) });
          return Promise.resolve(bridgeDiagListener(message, sender));
        },
      },
    },
  });
  const page = Object.assign({ addEventListener() {} }, pageWindow);
  vm.runInNewContext(bridgeSource, {
    URL, window: page, location: { href: sender.url },
    cloneInto: (value) => value, exportFunction: (fn) => fn,
    __LHAddonRuntimeCore: { validatePayload() {} },
    browser: { runtime: {
      async sendMessage(message) {
        backgroundContentListener(message, sender);
        return { type: "bundleInfo", revision: "a".repeat(64), sourceRevision: "r",
          addons: [], fileCount: 0, totalBytes: 0, pageCount: 0, pageSize: 32, chunkBytes: 32768 };
      },
      onMessage: { addListener(fn) { bridgeDiagListener = fn; } },
    } },
  });
  const diagnosticsPosts = () => posted.filter((message) => message.type === "workerDiagnostics");
  return {
    posted,
    diagnosticsPosts,
    sender,
    sentToTab,
    requestFromNative(requestId) {
      portListener({ type: "workerDiagnosticsRequest", requestId: requestId });
      return new Promise((resolve) => setImmediate(() => setImmediate(resolve)));
    },
  };
}

function diagnosticsOverlayCore(snapshot) {
  return { workerDiagnosticsSnapshot() { return snapshot; } };
}

test("native worker diagnostics requests are relayed and sanitized end to end", async () => {
  const relay = setupWorkerDiagnosticsRelay({
    wrappedJSObject: {
      __LHAddonWorkerOverlayCore: diagnosticsOverlayCore({
        liveWorkers: 2,
        maxWorkers: 512,
        totals: { booted: 2, failed: 1, terminated: 0 },
        pthreadPool: null,
        hardwareConcurrency: 4,
        requestPressure: { granted: 1, peakGranted: 2, queued: 0, peakQueued: 1, maxInflight: 16, maxPending: 32 },
        mask: { shared: true, maskBytes: 64, maxMaskBytes: 128, bootsServed: 3, fallbackCopies: 0, aggregateMaskBytesAllocated: 64 },
        workers: [
          { id: 1, name: "em-pthread", state: "ready", createdAt: 10, lastChange: 20 },
          { id: "bad", name: "x", state: "ready", createdAt: 0, lastChange: 0 },
          { id: 2, name: "em-pthread-bad", state: "bogus", createdAt: -5, lastChange: 99999999999999 },
        ],
        capturedAt: 50,
        workerUrls: ["https://secret.example/w.js"],
      }),
    },
  });
  relay.requestFromNative("native-worker-diag-1");
  await new Promise((resolve) => setImmediate(resolve));
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(relay.sentToTab.length, 1);
  assert.equal(relay.sentToTab[0].tabId, 7);
  assert.deepEqual(relay.sentToTab[0].message, { type: "workerDiagnosticsRequest", requestId: "native-worker-diag-1" });
  const responses = relay.diagnosticsPosts();
  assert.equal(responses.length, 1);
  const response = responses[0];
  assert.equal(response.type, "workerDiagnostics");
  assert.equal(response.requestId, "native-worker-diag-1");
  const snap = response.snapshot;
  assert.equal(snap.liveWorkers, 2);
  assert.equal(snap.maxWorkers, 512);
  assert.deepEqual(snap.totals, { booted: 2, failed: 1, terminated: 0 });
  assert.equal(snap.pthreadPool, null);
  assert.equal(snap.hardwareConcurrency, 4);
  assert.deepEqual(snap.requestPressure, { granted: 1, peakGranted: 2, queued: 0, peakQueued: 1, maxInflight: 16, maxPending: 32 });
  assert.deepEqual(snap.mask, { shared: true, maskBytes: 64, maxMaskBytes: 128, bootsServed: 3, fallbackCopies: 0, aggregateMaskBytesAllocated: 64 });
  assert.equal(snap.workers.length, 2, "malformed worker entries must be dropped");
  assert.deepEqual(snap.workers[0], { id: 1, name: "em-pthread", state: "ready", createdAt: 10, lastChange: 20 });
  assert.equal(snap.workers[1].state, "unknown");
  assert.equal(snap.workers[1].name, "em-pthread-bad");
  assert.equal(snap.workers[1].createdAt, 0);
  assert.equal(snap.workers[1].lastChange, 0);
  assert.equal(snap.capturedAt, 50);
  const flat = JSON.stringify(response);
  assert.ok(!flat.includes("secret"));
  assert.ok(!flat.includes("://"));
  assert.ok(!flat.includes("workerUrls"));
});

test("malformed page snapshots are relayed as unavailable instead of trusted", async () => {
  const relay = setupWorkerDiagnosticsRelay({
    wrappedJSObject: {
      __LHAddonWorkerOverlayCore: diagnosticsOverlayCore("not-an-object"),
    },
  });
  await relay.requestFromNative("native-worker-diag-2");
  await new Promise((resolve) => setImmediate(resolve));
  const responses = relay.diagnosticsPosts();
  assert.equal(responses.length, 1);
  assert.deepEqual(responses[0], { type: "workerDiagnostics", requestId: "native-worker-diag-2", snapshot: null });
});

test("a page without the worker overlay reports an unavailable snapshot", async () => {
  const relay = setupWorkerDiagnosticsRelay({});
  await relay.requestFromNative("native-worker-diag-3");
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(relay.sentToTab.length, 1);
  const responses = relay.diagnosticsPosts();
  assert.equal(responses.length, 1);
  assert.deepEqual(responses[0], { type: "workerDiagnostics", requestId: "native-worker-diag-3", snapshot: null });
});

test("a failed tab delivery still answers the native request with null", async () => {
  const posted = [];
  let portListener;
  let backgroundContentListener = () => undefined;
  const port = {
    onMessage: { addListener(fn) { portListener = fn; } },
    onDisconnect: { addListener() {} },
    postMessage(message) { posted.push(JSON.parse(JSON.stringify(message))); },
  };
  const sender = { id: "extension", frameId: 0, url: "https://lasthavens.com/play", tab: { id: 7 } };
  vm.runInNewContext(backgroundSource, {
    URL, setTimeout: () => 0, clearTimeout() {},
    browser: {
      runtime: {
        id: sender.id,
        connectNative: () => port,
        onMessage: { addListener(fn) { backgroundContentListener = fn; } },
      },
      tabs: { sendMessage() { return Promise.reject(new Error("no receiver")); } },
    },
  });
  backgroundContentListener({ type: "startupDiagnostic", detail: "bridge startup_timeout" }, sender);
  portListener({ type: "workerDiagnosticsRequest", requestId: "native-worker-diag-4" });
  await new Promise((resolve) => setImmediate(resolve));
  await new Promise((resolve) => setImmediate(resolve));
  const responses = posted.filter((message) => message.type === "workerDiagnostics");
  assert.equal(responses.length, 1);
  assert.deepEqual(responses[0], { type: "workerDiagnostics", requestId: "native-worker-diag-4", snapshot: null });
});

const backgroundFilename = fileURLToPath(
  new URL("../app/src/main/assets/extensions/addon-bridge/background.js", import.meta.url),
);
const bridgeFilename = fileURLToPath(bridgeSourcePath);
const validatorFilename = fileURLToPath(validatorPath);

function flushAsync() {
  return new Promise((resolve) => setImmediate(() => setImmediate(resolve)));
}

function createFakeClock(initialNow = 1_000_000) {
  let now = initialNow;
  let nextTimerId = 1;
  const timers = new Map();
  const scheduledDelays = [];

  function setFakeTimeout(callback, delay = 0) {
    const numericDelay = Math.max(0, Number(delay) || 0);
    const id = nextTimerId++;
    scheduledDelays.push(numericDelay);
    timers.set(id, { id, dueAt: now + numericDelay, callback });
    return id;
  }

  function clearFakeTimeout(id) {
    timers.delete(id);
  }

  async function advanceBy(ms) {
    const target = now + Math.max(0, ms);
    while (true) {
      let earliest = null;
      for (const timer of timers.values()) {
        if (timer.dueAt <= target && (earliest === null || timer.dueAt < earliest.dueAt)) {
          earliest = timer;
        }
      }
      if (earliest === null) {
        break;
      }
      timers.delete(earliest.id);
      now = earliest.dueAt;
      earliest.callback();
      await flushAsync();
    }
    now = target;
    await flushAsync();
  }

  return {
    Date: { now: () => now, parse: Date.parse, UTC: Date.UTC },
    setTimeout: setFakeTimeout,
    clearTimeout: clearFakeTimeout,
    scheduledDelays,
    pendingTimers: () => timers.size,
    advanceBy,
  };
}

function createMockNativePort(onPost) {
  const messageListeners = [];
  const disconnectListeners = [];
  const posted = [];
  let disconnected = false;
  let failPostMessage = false;

  const port = {
    onMessage: {
      addListener(fn) {
        messageListeners.push(fn);
      },
    },
    onDisconnect: {
      addListener(fn) {
        disconnectListeners.push(fn);
      },
    },
    postMessage(rawMessage) {
      if (failPostMessage) {
        throw new Error("port closed");
      }
      const message = JSON.parse(JSON.stringify(rawMessage));
      posted.push(message);
      if (typeof onPost === "function") {
        onPost(message, api);
      }
    },
    disconnect() {
      disconnected = true;
    },
  };

  const api = {
    port,
    posted,
    isDisconnected: () => disconnected,
    setFailPostMessage(value) {
      failPostMessage = value;
    },
    sendFromNative(message) {
      for (const listener of [...messageListeners]) {
        listener(JSON.parse(JSON.stringify(message)));
      }
    },
    triggerDisconnect() {
      disconnected = true;
      for (const listener of [...disconnectListeners]) {
        listener();
      }
    },
  };
  return api;
}

function setupBackgroundHarness({
  connectNative,
  clock = createFakeClock(),
  runtimeId = "lasthaven-addon-bridge@neonyne",
} = {}) {
  let contentListener = null;
  const context = vm.createContext({
    URL,
    Date: clock.Date,
    setTimeout: clock.setTimeout,
    clearTimeout: clock.clearTimeout,
    browser: {
      runtime: {
        id: runtimeId,
        connectNative(appName) {
          assert.equal(appName, "neonyneAddonBridge");
          return connectNative(appName);
        },
        onMessage: {
          addListener(fn) {
            contentListener = fn;
          },
        },
      },
    },
  });
  vm.runInContext(backgroundSource, context, { filename: backgroundFilename });
  const defaultSender = {
    id: runtimeId,
    frameId: 0,
    url: "https://lasthavens.com/play",
    tab: { id: 1 },
  };
  return {
    clock,
    defaultSender,
    sendContentMessage(message, ...senderArgs) {
      const effectiveSender = senderArgs.length > 0 ? senderArgs[0] : defaultSender;
      const result = contentListener(message, effectiveSender);
      if (result === undefined) {
        return undefined;
      }
      return Promise.resolve(result).then((resolved) =>
        resolved === undefined ? undefined : JSON.parse(JSON.stringify(resolved)),
      );
    },
  };
}

function createNativeBundleHandler({
  revision = "b".repeat(64),
  sourceRevision = "lib-rev-1",
  addons = [],
  bootstrapPlan = { addons: [], blocked: [] },
  intercept = null,
} = {}) {
  const addonFolders = addons.map((addon) => addon.folder);
  const manifestFiles = [];
  const fileMap = new Map();
  let totalBytes = 0;

  for (const addon of addons) {
    for (const [path, content] of Object.entries(addon.files)) {
      const bytes = Buffer.isBuffer(content) ? content : Buffer.from(content, "utf8");
      manifestFiles.push({ folder: addon.folder, path, sizeBytes: bytes.length });
      fileMap.set(`${addon.folder}/${path}`, bytes);
      totalBytes += bytes.length;
    }
  }

  const pageSize = 32;
  const chunkBytes = 32 * 1024;
  const pageCount = Math.ceil(manifestFiles.length / pageSize);

  function defaultReply(message) {
    if (message.type === "ping") {
      return { type: "ack", requestId: message.requestId };
    }
    if (message.type === "getBundleInfo") {
      return {
        type: "bundleInfo",
        requestId: message.requestId,
        revision,
        sourceRevision,
        addons: addonFolders,
        fileCount: manifestFiles.length,
        totalBytes,
        pageCount,
        pageSize,
        chunkBytes,
      };
    }
    if (message.type === "getBundleManifestPage") {
      const page = Number(message.page);
      const start = page * pageSize;
      const files = manifestFiles.slice(start, start + pageSize);
      return {
        type: "bundleManifestPage",
        requestId: message.requestId,
        revision,
        page,
        files,
      };
    }
    if (message.type === "getFileChunk") {
      const offset = Number(message.offset);
      const bytes = fileMap.get(`${message.folder}/${message.path}`);
      if (!bytes || offset < 0 || offset >= bytes.length) {
        return { type: "error", requestId: message.requestId, error: "invalidOffset" };
      }
      const slice = bytes.subarray(offset, Math.min(offset + chunkBytes, bytes.length));
      return {
        type: "fileChunk",
        requestId: message.requestId,
        revision,
        folder: message.folder,
        path: message.path,
        offset,
        totalBytes: bytes.length,
        data: slice.toString("base64"),
        done: offset + slice.length === bytes.length,
      };
    }
    if (message.type === "getBootstrapPlan") {
      return {
        type: "bootstrapPlan",
        requestId: message.requestId,
        revision,
        sourceRevision,
        addons: bootstrapPlan.addons,
        blocked: bootstrapPlan.blocked,
      };
    }
    return null;
  }

  return (message, portHandle) => {
    const reply = intercept ? intercept(message, defaultReply, portHandle) : defaultReply(message);
    if (reply !== null && reply !== undefined) {
      queueMicrotask(() => portHandle.sendFromNative(reply));
    }
  };
}

function structuredCloneForPage(value, options) {
  if (value === null || typeof value !== "object") {
    if (typeof value === "function") {
      return options && options.cloneFunctions ? value : undefined;
    }
    return value;
  }
  if (Array.isArray(value)) {
    return Array.from(value, (item) => structuredCloneForPage(item, options));
  }
  const clone = Object.getPrototypeOf(value) === null ? Object.create(null) : {};
  for (const key of Object.keys(value)) {
    const field = value[key];
    if (typeof field === "function" && !(options && options.cloneFunctions)) {
      continue;
    }
    clone[key] = structuredCloneForPage(field, options);
  }
  return clone;
}

function setupEndToEndBridge({
  pageUrl = "https://lasthavens.com/play",
  nativeHandler,
  clock = createFakeClock(),
  prepareWindow = null,
  includeCore = true,
} = {}) {
  const nativePort = createMockNativePort(nativeHandler);
  const bg = setupBackgroundHarness({
    clock,
    connectNative: () => nativePort.port,
  });

  const pageRealm = {};
  const isolatedWindow = {
    wrappedJSObject: pageRealm,
    addEventListener() {},
  };
  if (typeof prepareWindow === "function") {
    prepareWindow(pageRealm, isolatedWindow);
  }

  let bundleClones = 0;
  const sender = {
    id: bg.defaultSender.id,
    frameId: 0,
    url: pageUrl,
    tab: { id: 11 },
  };
  const contentContext = vm.createContext({
    URL,
    atob,
    btoa,
    Uint8Array,
    WeakSet,
    Date: clock.Date,
    setTimeout: clock.setTimeout,
    clearTimeout: clock.clearTimeout,
    window: isolatedWindow,
    location: { href: pageUrl },
    exportFunction: (fn) => fn,
    cloneInto: (value, _target, options) => {
      if (value && typeof value === "object" && Array.isArray(value.addons) && typeof value.revision === "string" && !("blocked" in value)) {
        bundleClones += 1;
      }
      return structuredCloneForPage(value, options);
    },
    browser: {
      runtime: {
        sendMessage(message) {
          return Promise.resolve(bg.sendContentMessage(message, sender));
        },
        onMessage: { addListener() {} },
      },
    },
  });
  if (includeCore) {
    vm.runInContext(validatorSource, contentContext, { filename: validatorFilename });
  }
  vm.runInContext(bridgeSource, contentContext, { filename: bridgeFilename });

  return {
    clock,
    nativePort,
    pageRealm,
    getBundleCloneCount: () => bundleClones,
  };
}

test("background accepts content requests only from top-level approved game routes", async () => {
  const nativeHandler = createNativeBundleHandler();
  const nativePort = createMockNativePort(nativeHandler);
  const bg = setupBackgroundHarness({ connectNative: () => nativePort.port });
  await flushAsync();
  nativePort.posted.length = 0;

  for (const allowedUrl of [
    "https://lasthavens.com/play",
    "https://lasthavens.com/play/",
    "https://alt.lasthavens.com/play",
    "https://alt.lasthavens.com/play/?realm=1#login",
  ]) {
    const response = await bg.sendContentMessage(
      { type: "getBundleInfo" },
      { id: bg.defaultSender.id, frameId: 0, url: allowedUrl },
    );
    assert.equal(response.type, "bundleInfo", allowedUrl);
  }
  assert.equal(nativePort.posted.length, 4);
  nativePort.posted.length = 0;

  const rejectedSenders = [
    null,
    undefined,
    { id: "other-extension@example", frameId: 0, url: "https://lasthavens.com/play" },
    { id: bg.defaultSender.id, frameId: 1, url: "https://lasthavens.com/play" },
    { id: bg.defaultSender.id, url: "https://lasthavens.com/play" },
    { id: bg.defaultSender.id, frameId: 0, url: "not a valid url" },
    { id: bg.defaultSender.id, frameId: 0, url: "http://lasthavens.com/play" },
    { id: bg.defaultSender.id, frameId: 0, url: "https://evil.example.com/play" },
    { id: bg.defaultSender.id, frameId: 0, url: "https://lasthavens.com:8443/play" },
    { id: bg.defaultSender.id, frameId: 0, url: "https://user:pass@lasthavens.com/play" },
    { id: bg.defaultSender.id, frameId: 0, url: "https://lasthavens.com/play/nested" },
    { id: bg.defaultSender.id, frameId: 0, url: "https://lasthavens.com/" },
  ];
  for (const badSender of rejectedSenders) {
    assert.equal(bg.sendContentMessage({ type: "getBundleInfo" }, badSender), undefined);
  }
  assert.equal(nativePort.posted.length, 0);
});

test("background validates content request types, bounds and path safety before native relay", async () => {
  const revision = "c".repeat(64);
  const nativePort = createMockNativePort((message, handle) => {
    queueMicrotask(() => handle.sendFromNative({ type: "ack", requestId: message.requestId }));
  });
  const bg = setupBackgroundHarness({ connectNative: () => nativePort.port });
  await flushAsync();
  nativePort.posted.length = 0;

  await bg.sendContentMessage({ type: "getBundleInfo" });
  await bg.sendContentMessage({ type: "getBootstrapPlan" });
  await bg.sendContentMessage({ type: "getBundleManifestPage", revision, page: "0" });
  await bg.sendContentMessage({ type: "getBundleManifestPage", revision, page: "31" });
  await bg.sendContentMessage({
    type: "getFileChunk",
    revision,
    folder: "QuestHelper_2",
    path: "Modules/Core-Init.lua",
    offset: "0",
  });
  await bg.sendContentMessage({
    type: "getFileChunk",
    revision,
    folder: "QuestHelper-2",
    path: "Data.bin",
    offset: String(16 * 1024 * 1024 - 1),
  });

  assert.equal(nativePort.posted.length, 6);
  assert.equal(nativePort.posted[0].type, "getBundleInfo");
  assert.equal(nativePort.posted[1].type, "getBootstrapPlan");
  assert.equal(nativePort.posted[2].page, "0");
  assert.equal(nativePort.posted[3].page, "31");
  assert.equal(nativePort.posted[4].folder, "QuestHelper_2");
  assert.equal(nativePort.posted[5].offset, String(16 * 1024 * 1024 - 1));
  nativePort.posted.length = 0;

  const invalidMessages = [
    null,
    "getBundleInfo",
    ["getBundleInfo"],
    {},
    { type: "ping" },
    { type: "listAddons" },
    { type: "getBundleInfo", extra: 1 },
    { type: "getBootstrapPlan", requestId: "forged" },
    { type: "getBundleManifestPage", revision: "short", page: "0" },
    { type: "getBundleManifestPage", revision: "C".repeat(64), page: "0" },
    { type: "getBundleManifestPage", revision, page: 0 },
    { type: "getBundleManifestPage", revision, page: "01" },
    { type: "getBundleManifestPage", revision, page: "-1" },
    { type: "getBundleManifestPage", revision, page: "32" },
    { type: "getBundleManifestPage", revision, page: "0", extra: true },
    { type: "getFileChunk", revision, folder: "Blizzard_UI", path: "a.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "blizzard_combat", path: "a.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "", path: "a.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "A".repeat(129), path: "a.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "Bad.Folder", path: "a.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "Addon", path: "../escape.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "Addon", path: "./a.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "Addon", path: "/abs.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "Addon", path: "a\\b.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "Addon", path: "a:b.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "Addon", path: "a\u0000b.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "Addon", path: "a//b.lua", offset: "0" },
    { type: "getFileChunk", revision, folder: "Addon", path: "a/".repeat(257), offset: "0" },
    { type: "getFileChunk", revision, folder: "Addon", path: "a.lua", offset: 0 },
    { type: "getFileChunk", revision, folder: "Addon", path: "a.lua", offset: "00" },
    { type: "getFileChunk", revision, folder: "Addon", path: "a.lua", offset: String(16 * 1024 * 1024) },
    { type: "getFileChunk", revision, folder: "Addon", path: "a.lua", offset: "0", extra: 1 },
  ];

  for (const invalid of invalidMessages) {
    const response = await bg.sendContentMessage(invalid);
    assert.deepEqual(response, { type: "error", error: "invalidRequest" });
  }
  assert.equal(nativePort.posted.length, 0);
});

test("background reconnects with bounded exponential backoff and reports handshake and recovery diagnostics", async () => {
  const clock = createFakeClock();
  let attempts = 0;
  let activePort = null;
  const bg = setupBackgroundHarness({
    clock,
    connectNative() {
      attempts += 1;
      if (attempts <= 8) {
        throw new Error("native host not ready");
      }
      activePort = createMockNativePort((message, handle) => {
        if (message.type === "ping") {
          if (attempts === 11) {
            queueMicrotask(() => handle.triggerDisconnect());
            return;
          }
          queueMicrotask(() => {
            handle.sendFromNative({
              type: attempts === 9 || attempts === 12 ? "ack" : "unexpected",
              requestId: message.requestId,
            });
          });
        }
      });
      return activePort.port;
    },
  });

  const expectedBackoff = [250, 500, 1000, 2000, 4000, 8000, 16000, 30000];
  for (let i = 0; i < expectedBackoff.length; i += 1) {
    assert.equal(clock.scheduledDelays[i], expectedBackoff[i]);
    await clock.advanceBy(expectedBackoff[i]);
  }

  assert.equal(attempts, 9);
  assert.ok(activePort !== null);
  assert.deepEqual(
    activePort.posted.filter((msg) => msg.type === "startupDiagnostic"),
    [{ type: "startupDiagnostic", detail: "bridge reconnect_failed" }],
  );

  // Successful ack resets reconnectDelayMs back to 250ms; verify on next disconnect and bad ping.
  const delayCountBeforeDisconnect = clock.scheduledDelays.length;
  activePort.triggerDisconnect();
  assert.equal(clock.scheduledDelays[delayCountBeforeDisconnect], 250);
  await clock.advanceBy(250);
  assert.equal(attempts, 10);
  assert.deepEqual(
    activePort.posted.filter((msg) => msg.type === "startupDiagnostic"),
    [{ type: "startupDiagnostic", detail: "bridge handshake_failed" }],
  );

  // Disconnecting mid-handshake marks reconnectFailed so the subsequent ack reports reconnect_failed.
  activePort.triggerDisconnect();
  await clock.advanceBy(500);
  assert.equal(attempts, 11);
  await clock.advanceBy(1000);
  assert.equal(attempts, 12);
  assert.deepEqual(
    activePort.posted.filter((msg) => msg.type === "startupDiagnostic"),
    [{ type: "startupDiagnostic", detail: "bridge reconnect_failed" }],
  );

  // Confirm background still serves content requests after reconnect.
  const pendingPromise = bg.sendContentMessage({ type: "getBundleInfo" });
  await flushAsync();
  const nativeReq = activePort.posted.find((msg) => msg.type === "getBundleInfo");
  activePort.sendFromNative({ type: "bundleInfo", requestId: nativeReq.requestId, ok: true });
  const reply = await pendingPromise;
  assert.equal(reply.ok, true);
});

test("background queues waiters while disconnected, enforces MAX_PORT_WAITERS and expires hung waiters", async () => {
  const clock = createFakeClock();
  let allowConnect = false;
  let connectedPort = null;
  const bg = setupBackgroundHarness({
    clock,
    connectNative() {
      if (!allowConnect) {
        throw new Error("offline");
      }
      connectedPort = createMockNativePort((message, handle) => {
        queueMicrotask(() =>
          handle.sendFromNative({
            type: message.type === "ping" ? "ack" : "bundleInfo",
            requestId: message.requestId,
          }),
        );
      });
      return connectedPort.port;
    },
  });

  // Queue 8 port waiters while disconnected; the 9th must fail closed immediately.
  const timedOutWaiters = Array.from({ length: 8 }, () =>
    bg.sendContentMessage({ type: "getBundleInfo" }),
  );
  const overflow = await bg.sendContentMessage({ type: "getBundleInfo" });
  assert.deepEqual(overflow, { type: "error", error: "native_unavailable" });

  // Advance past REQUEST_TIMEOUT_MS (15000ms) while still offline: all 8 waiters expire cleanly.
  await clock.advanceBy(15_000);
  const expiredResults = await Promise.all(timedOutWaiters);
  for (const result of expiredResults) {
    assert.deepEqual(result, { type: "error", error: "native_unavailable" });
  }

  // Queue fresh waiters, then bring the native port online before timeout and verify FIFO wake-up.
  const queuedBeforeReconnect = [
    bg.sendContentMessage({ type: "getBundleInfo" }),
    bg.sendContentMessage({ type: "getBootstrapPlan" }),
  ];
  allowConnect = true;
  await clock.advanceBy(30_000);
  const wokenResults = await Promise.all(queuedBeforeReconnect);
  assert.equal(wokenResults[0].type, "bundleInfo");
  assert.equal(wokenResults[1].type, "bundleInfo");
});

test("background enforces MAX_PENDING_REQUESTS, request timeouts, postMessage failures and stale disconnects", async () => {
  const clock = createFakeClock();
  const ports = [];
  const bg = setupBackgroundHarness({
    clock,
    connectNative() {
      const mock = createMockNativePort((message, handle) => {
        if (message.type === "ping") {
          queueMicrotask(() => handle.sendFromNative({ type: "ack", requestId: message.requestId }));
        }
      });
      ports.push(mock);
      return mock.port;
    },
  });
  await flushAsync();
  const firstPort = ports[0];

  // Fill all 8 pending slots; the 9th concurrent request fails with native_unavailable.
  const inflight = Array.from({ length: 8 }, () => bg.sendContentMessage({ type: "getBundleInfo" }));
  await flushAsync();
  const ninth = await bg.sendContentMessage({ type: "getBundleInfo" });
  assert.deepEqual(ninth, { type: "error", error: "native_unavailable" });

  // Advance 15000ms: the first timed-out request reports native_timeout and resets the port,
  // rejecting the remaining 7 pending requests with native_disconnected and disconnecting the port.
  await clock.advanceBy(15_000);
  const timeoutResults = await Promise.all(inflight);
  assert.deepEqual(timeoutResults[0], { type: "error", error: "native_timeout" });
  for (let i = 1; i < timeoutResults.length; i += 1) {
    assert.deepEqual(timeoutResults[i], { type: "error", error: "native_disconnected" });
  }
  assert.equal(firstPort.isDisconnected(), true);

  // Advance 250ms to establish the second port; firing disconnect on the stale first port is a no-op.
  await clock.advanceBy(250);
  assert.equal(ports.length, 2);
  const secondPort = ports[1];
  const liveReq = bg.sendContentMessage({ type: "getBundleInfo" });
  await flushAsync();
  firstPort.triggerDisconnect();
  const postedReq = secondPort.posted.find((msg) => msg.type === "getBundleInfo");
  secondPort.sendFromNative({ type: "bundleInfo", requestId: postedReq.requestId, alive: true });
  assert.equal((await liveReq).alive, true);

  // Synchronous postMessage failure cleans up pending state, resets the port and schedules reconnect;
  // malformed native frames and duplicate disconnect/diagnostic failures are ignored safely.
  secondPort.sendFromNative(null);
  secondPort.sendFromNative("not-an-object");
  secondPort.sendFromNative({ type: "ack" });
  secondPort.setFailPostMessage(true);
  assert.equal(
    bg.sendContentMessage({ type: "startupDiagnostic", detail: "unhandled rejection" }),
    undefined,
  );
  const failedPost = await bg.sendContentMessage({ type: "getBundleInfo" });
  assert.deepEqual(failedPost, { type: "error", error: "native_disconnected" });
  assert.equal(secondPort.isDisconnected(), true);
  const timersAfterReset = clock.pendingTimers();
  secondPort.triggerDisconnect();
  assert.equal(clock.pendingTimers(), timersAfterReset);
});

test("end-to-end relay assembles multi-page manifests, multi-chunk binary files and empty files", async () => {
  const revision = "d".repeat(64);
  // 70,000 bytes spans 3 native 32 KiB chunks and 5 0x3fff-byte base64 re-encoding segments.
  const largeBinary = Buffer.alloc(70_000);
  for (let i = 0; i < largeBinary.length; i += 1) {
    largeBinary[i] = (i * 37 + 13) & 0xff;
  }

  const alphaFiles = {
    "Alpha.toc": "## Interface: 30300\ninit.js\nstyle.css\n",
    "init.js": "window.__alphaLoaded = true;\n",
    "style.css": ".alpha { opacity: 1; }\n",
    "empty.dat": Buffer.alloc(0),
    "Assets/Texture.blp": largeBinary,
  };
  // Add 30 small files so total fileCount across Alpha + Beta is 36 (> 32 -> 2 manifest pages).
  for (let i = 0; i < 30; i += 1) {
    alphaFiles[`Modules/part-${i}.lua`] = `-- module ${i}\n`;
  }
  const betaFiles = {
    "Beta.toc": "## Interface: 30300\nBeta.lua\n",
    "Beta.lua": "print('beta')\n",
  };

  const chunkRequests = [];
  const manifestPageRequests = [];
  const nativeHandler = createNativeBundleHandler({
    revision,
    sourceRevision: "library-v42",
    addons: [
      { folder: "Alpha", files: alphaFiles },
      { folder: "Beta", files: betaFiles },
    ],
    bootstrapPlan: {
      addons: [
        { folder: "Alpha", loadFiles: ["init.js", "style.css"] },
        { folder: "Beta", loadFiles: ["Beta.lua"] },
      ],
      blocked: [
        { folder: "BrokenDeps", reason: "missingDependencies" },
        { folder: "CyclicAddon", reason: "dependencyCycle" },
      ],
    },
    intercept(message, defaultReply) {
      if (message.type === "getBundleManifestPage") {
        manifestPageRequests.push(message.page);
      } else if (message.type === "getFileChunk") {
        chunkRequests.push({ folder: message.folder, path: message.path, offset: message.offset });
      }
      return defaultReply(message);
    },
  });

  const env = setupEndToEndBridge({
    pageUrl: "https://alt.lasthavens.com/play/",
    nativeHandler,
  });

  const bridge = env.pageRealm.__LASTHAVEN_ADDON_BRIDGE__;
  assert.ok(bridge, "bridge must be published synchronously at document_start");
  assert.deepEqual(bridge.getState(), { ready: false, error: null });
  assert.equal(bridge.getBundle(), null);
  assert.equal(bridge.getRevision(), null);
  assert.equal(bridge.getBootstrapPlan(), null);

  await flushAsync();
  for (let i = 0; i < 20 && bridge.getBootstrapPlan() === null; i += 1) {
    await flushAsync();
  }

  assert.deepEqual(bridge.getState(), { ready: true, error: null });
  assert.equal(bridge.getRevision(), revision);
  assert.deepEqual(manifestPageRequests, ["0", "1"]);
  assert.equal(
    chunkRequests.some((req) => req.path === "empty.dat"),
    false,
    "0-byte files must not issue getFileChunk requests",
  );
  assert.deepEqual(
    chunkRequests.filter((req) => req.path === "Assets/Texture.blp").map((req) => req.offset),
    ["0", "32768", "65536"],
  );

  const bundleFirst = bridge.getBundle();
  const bundleSecond = bridge.getBundle();
  assert.equal(bundleFirst, bundleSecond, "page bundle clone must be reused for the same revision");
  assert.equal(env.getBundleCloneCount(), 1);
  assert.equal(Object.isFrozen(bundleFirst), true);
  assert.equal(Object.isFrozen(bundleFirst.addons), true);
  assert.equal(Object.isFrozen(bundleFirst.addons[0]), true);
  assert.equal(Object.isFrozen(bundleFirst.addons[0].files), true);

  const alpha = bundleFirst.addons.find((entry) => entry.folder === "Alpha");
  assert.equal(alpha.files["empty.dat"], "");
  assert.deepEqual(Buffer.from(alpha.files["Assets/Texture.blp"], "base64"), largeBinary);

  const plan = bridge.getBootstrapPlan();
  assert.deepEqual(plan, {
    revision,
    addons: [
      { folder: "Alpha", loadFiles: ["init.js", "style.css"] },
      { folder: "Beta", loadFiles: ["Beta.lua"] },
    ],
    blocked: [
      { folder: "BrokenDeps", reason: "missingDependencies" },
      { folder: "CyclicAddon", reason: "dependencyCycle" },
    ],
  });
  assert.equal("sourceRevision" in plan, false);
});

test("bridge retries transient native unavailability with bounded backoff and recovers or times out", async () => {
  const revision = "e".repeat(64);
  const TransientCodes = ["unavailable", "native_unavailable", "native_disconnected"];
  let bundleAttempts = 0;
  const recoveryClock = createFakeClock();
  const recoveryHandler = createNativeBundleHandler({
    revision,
    addons: [{ folder: "RecAddon", files: { "RecAddon.toc": "## Interface: 30300\n" } }],
    bootstrapPlan: { addons: [{ folder: "RecAddon", loadFiles: [] }], blocked: [] },
    intercept(message, defaultReply) {
      if (message.type === "getBundleInfo") {
        const code = TransientCodes[bundleAttempts];
        bundleAttempts += 1;
        if (code) {
          return { type: "error", requestId: message.requestId, error: code };
        }
      }
      return defaultReply(message);
    },
  });

  const recovered = setupEndToEndBridge({ clock: recoveryClock, nativeHandler: recoveryHandler });
  await flushAsync();
  assert.equal(recovered.pageRealm.__LASTHAVEN_ADDON_BRIDGE__.getState().ready, false);

  await recoveryClock.advanceBy(250);
  await recoveryClock.advanceBy(500);
  await recoveryClock.advanceBy(750);
  await flushAsync();

  assert.equal(bundleAttempts, 4);
  assert.deepEqual(recovered.pageRealm.__LASTHAVEN_ADDON_BRIDGE__.getState(), {
    ready: true,
    error: null,
  });
  assert.equal(recovered.pageRealm.__LASTHAVEN_ADDON_BRIDGE__.getRevision(), revision);
  assert.deepEqual(recovered.pageRealm.__LASTHAVEN_ADDON_BRIDGE__.getBootstrapPlan(), {
    revision,
    addons: [{ folder: "RecAddon", loadFiles: [] }],
    blocked: [],
  });

  // Persistent unavailability past MAX_STARTUP_WAIT_MS (20000ms) fails closed with startup_timeout.
  const timeoutClock = createFakeClock();
  let planRequestedOnTimeout = false;
  const timeoutHandler = createNativeBundleHandler({
    revision,
    intercept(message, defaultReply) {
      if (message.type === "getBundleInfo") {
        return { type: "error", requestId: message.requestId, error: "unavailable" };
      }
      if (message.type === "getBootstrapPlan") {
        planRequestedOnTimeout = true;
      }
      return defaultReply(message);
    },
  });

  const timedOut = setupEndToEndBridge({ clock: timeoutClock, nativeHandler: timeoutHandler });
  await flushAsync();
  await timeoutClock.advanceBy(25_000);

  const timeoutBridge = timedOut.pageRealm.__LASTHAVEN_ADDON_BRIDGE__;
  assert.deepEqual(timeoutBridge.getState(), { ready: true, error: "unavailable" });
  assert.equal(timeoutBridge.getBundle(), null);
  assert.equal(planRequestedOnTimeout, false);
  assert.deepEqual(
    timedOut.nativePort.posted.filter((msg) => msg.type === "startupDiagnostic"),
    [{ type: "startupDiagnostic", detail: "bridge startup_timeout" }],
  );
});

test("bridge fails closed without retrying when native bundle or chunk responses violate integrity", async () => {
  const revision = "f".repeat(64);
  const baseAddons = [
    {
      folder: "UnitAddon",
      files: {
        "UnitAddon.toc": "## Interface: 30300\n",
        "data.bin": Buffer.from("0123456789abcdef", "utf8"),
      },
    },
  ];

  const eightMiBSize = 8 * 1024 * 1024;
  const fullChunkBase64 = Buffer.alloc(32 * 1024).toString("base64");
  const cases = [
    {
      name: "unexpected response type from native",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getBundleInfo") {
          return { type: "ack", requestId: message.requestId };
        }
        return reply;
      },
    },
    {
      name: "malformed bundleInfo pageCount",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getBundleInfo") {
          return { ...reply, pageCount: 99 };
        }
        return reply;
      },
    },
    {
      name: "bundleInfo case-colliding addon folders",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getBundleInfo") {
          return { ...reply, addons: ["UnitAddon", "unitaddon"] };
        }
        return reply;
      },
    },
    {
      name: "manifest page wrong page index",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getBundleManifestPage") {
          return { ...reply, page: 1 };
        }
        return reply;
      },
    },
    {
      name: "manifest page descriptor with unsafe path",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getBundleManifestPage") {
          return {
            ...reply,
            files: [{ folder: "UnitAddon", path: "../escape.lua", sizeBytes: 0 }],
          };
        }
        return reply;
      },
    },
    {
      name: "manifest page case-colliding file paths",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getBundleManifestPage") {
          return {
            ...reply,
            files: [
              { folder: "UnitAddon", path: "UnitAddon.toc", sizeBytes: 0 },
              { folder: "UnitAddon", path: "unitaddon.toc", sizeBytes: 0 },
            ],
          };
        }
        return reply;
      },
    },
    {
      name: "manifest page listedFiles mismatch",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getBundleManifestPage") {
          return { ...reply, files: [reply.files[0]] };
        }
        return reply;
      },
    },
    {
      name: "manifest page totalBytes mismatch",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getBundleManifestPage") {
          return {
            ...reply,
            files: reply.files.map((file) =>
              file.path === "data.bin" ? { ...file, sizeBytes: 4 } : file,
            ),
          };
        }
        return reply;
      },
    },
    {
      name: "manifest aggregate bytes exceed 16 MiB",
      expectedError: "payloadTooLarge",
      addons: [
        {
          folder: "HugeAddon",
          files: {
            "HugeAddon.toc": "",
            "a.bin": "x",
            "b.bin": "y",
            "c.bin": "z",
          },
        },
      ],
      mutate(message, reply) {
        if (message.type === "getBundleInfo") {
          return { ...reply, totalBytes: 16 * 1024 * 1024 };
        }
        if (message.type === "getBundleManifestPage") {
          return {
            ...reply,
            files: [
              { folder: "HugeAddon", path: "HugeAddon.toc", sizeBytes: 0 },
              { folder: "HugeAddon", path: "a.bin", sizeBytes: eightMiBSize },
              { folder: "HugeAddon", path: "b.bin", sizeBytes: eightMiBSize },
              { folder: "HugeAddon", path: "c.bin", sizeBytes: 1 },
            ],
          };
        }
        if (message.type === "getFileChunk") {
          const offset = Number(message.offset);
          return {
            type: "fileChunk",
            requestId: message.requestId,
            revision,
            folder: message.folder,
            path: message.path,
            offset,
            totalBytes: eightMiBSize,
            data: fullChunkBase64,
            done: offset + 32 * 1024 === eightMiBSize,
          };
        }
        return reply;
      },
    },
    {
      name: "fileChunk invalid base64 payload",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getFileChunk") {
          return { ...reply, data: "@@@@" };
        }
        return reply;
      },
    },
    {
      name: "fileChunk mismatched done flag",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getFileChunk") {
          return { ...reply, done: false };
        }
        return reply;
      },
    },
    {
      name: "fileChunk decoded length mismatch",
      expectedError: "invalidResponse",
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getFileChunk") {
          return { ...reply, data: Buffer.from("short").toString("base64") };
        }
        return reply;
      },
    },
    {
      name: "assembled bundle missing required addon TOC",
      expectedError: "invalidPayload",
      addons: [{ folder: "NoTocAddon", files: { "main.lua": "print(1)" } }],
      mutate(_message, reply) {
        return reply;
      },
    },
    {
      name: "oversized native error code is truncated to 32 chars",
      expectedError: "e".repeat(32),
      addons: baseAddons,
      mutate(message, reply) {
        if (message.type === "getBundleInfo") {
          return { type: "error", requestId: message.requestId, error: "e".repeat(60) };
        }
        return reply;
      },
    },
  ];

  for (const testCase of cases) {
    let infoCalls = 0;
    const handler = createNativeBundleHandler({
      revision,
      addons: testCase.addons,
      intercept(message, defaultReply) {
        if (message.type === "getBundleInfo") {
          infoCalls += 1;
        }
        return testCase.mutate(message, defaultReply(message));
      },
    });
    const env = setupEndToEndBridge({ nativeHandler: handler });
    for (let i = 0; i < 600 && !env.pageRealm.__LASTHAVEN_ADDON_BRIDGE__.getState().ready; i += 1) {
      await flushAsync();
    }
    const bridge = env.pageRealm.__LASTHAVEN_ADDON_BRIDGE__;
    assert.deepEqual(
      bridge.getState(),
      { ready: true, error: testCase.expectedError },
      testCase.name,
    );
    assert.equal(bridge.getBundle(), null, testCase.name);
    assert.equal(bridge.getRevision(), null, testCase.name);
    assert.equal(infoCalls, 1, `${testCase.name}: non-transient errors must not retry`);
    assert.deepEqual(
      env.nativePort.posted.filter((msg) => msg.type === "startupDiagnostic"),
      [{ type: "startupDiagnostic", detail: "bridge bundle_failed" }],
      testCase.name,
    );
  }
});

test("bridge records invalid bootstrap plans as bounded planError while keeping bundle operational", async () => {
  const revision = "1".repeat(64);
  const addons = [
    {
      folder: "ValidAddon",
      files: {
        "ValidAddon.toc": "## Interface: 30300\nentry.js\n",
        "entry.js": "void 0;\n",
      },
    },
  ];

  const badPlans = [
    { revision: "2".repeat(64), addons: [], blocked: [] },
    { revision, addons: [{ folder: "UnknownAddon", loadFiles: [] }], blocked: [] },
    {
      revision,
      addons: [
        { folder: "ValidAddon", loadFiles: [] },
        { folder: "validaddon", loadFiles: [] },
      ],
      blocked: [],
    },
    {
      revision,
      addons: [
        {
          folder: "ValidAddon",
          loadFiles: Array.from({ length: 257 }, (_, idx) => `f${idx}.js`),
        },
      ],
      blocked: [],
    },
    { revision, addons: [{ folder: "ValidAddon", loadFiles: ["missing.js"] }], blocked: [] },
    {
      revision,
      addons: [{ folder: "ValidAddon", loadFiles: ["entry.js", "ENTRY.JS"] }],
      blocked: [],
    },
    { revision, addons: [], blocked: [{ folder: "ValidAddon", reason: "notAllowedReason" }] },
  ];

  for (const badPlan of badPlans) {
    const handler = createNativeBundleHandler({
      revision,
      addons,
      bootstrapPlan: badPlan,
      intercept(message, defaultReply) {
        const reply = defaultReply(message);
        if (message.type === "getBootstrapPlan") {
          return { ...reply, revision: badPlan.revision };
        }
        return reply;
      },
    });
    const env = setupEndToEndBridge({ nativeHandler: handler });
    for (let i = 0; i < 12 && env.pageRealm.__LASTHAVEN_ADDON_BRIDGE__.getBootstrapPlan() === null; i += 1) {
      await flushAsync();
    }
    const bridge = env.pageRealm.__LASTHAVEN_ADDON_BRIDGE__;
    assert.deepEqual(bridge.getState(), { ready: true, error: null });
    assert.equal(bridge.getRevision(), revision);
    assert.equal(bridge.getBundle().addons.length, 1);
    assert.deepEqual(bridge.getBootstrapPlan(), { error: "invalidResponse" });
    assert.deepEqual(
      env.nativePort.posted.filter((msg) => msg.type === "startupDiagnostic"),
      [{ type: "startupDiagnostic", detail: "bridge plan_failed" }],
    );
  }
});

test("bridge stays inert off approved game routes and reports publish_failed when window property is locked", async () => {
  for (const disallowedUrl of [
    "not a url",
    "http://lasthavens.com/play",
    "https://evil.example.com/play",
    "https://lasthavens.com:8443/play",
    "https://user:pass@lasthavens.com/play",
    "https://lasthavens.com/account",
  ]) {
    let bundleRequested = false;
    const env = setupEndToEndBridge({
      pageUrl: disallowedUrl,
      nativeHandler: createNativeBundleHandler({
        intercept(message, defaultReply) {
          if (message.type === "getBundleInfo") {
            bundleRequested = true;
          }
          return defaultReply(message);
        },
      }),
    });
    await flushAsync();
    assert.equal(env.pageRealm.__LASTHAVEN_ADDON_BRIDGE__, undefined, disallowedUrl);
    assert.equal(bundleRequested, false, disallowedUrl);
  }

  // Missing __LHAddonRuntimeCore fails closed before touching the page.
  const withoutCore = setupEndToEndBridge({
    includeCore: false,
    nativeHandler: createNativeBundleHandler(),
  });
  await flushAsync();
  assert.equal(withoutCore.pageRealm.__LASTHAVEN_ADDON_BRIDGE__, undefined);

  // Locked non-configurable __LASTHAVEN_ADDON_BRIDGE__ triggers bridge publish_failed diagnostic.
  let bundleRequestedAfterPublishFailure = false;
  const locked = setupEndToEndBridge({
    prepareWindow(pageRealm) {
      Object.defineProperty(pageRealm, "__LASTHAVEN_ADDON_BRIDGE__", {
        value: null,
        configurable: false,
        writable: false,
      });
    },
    nativeHandler: createNativeBundleHandler({
      intercept(message, defaultReply) {
        if (message.type === "getBundleInfo") {
          bundleRequestedAfterPublishFailure = true;
        }
        return defaultReply(message);
      },
    }),
  });
  await flushAsync();
  assert.equal(bundleRequestedAfterPublishFailure, false);
  assert.deepEqual(
    locked.nativePort.posted.filter((msg) => msg.type === "startupDiagnostic"),
    [{ type: "startupDiagnostic", detail: "bridge publish_failed" }],
  );
});

