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
