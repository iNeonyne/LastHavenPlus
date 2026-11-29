import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import test from "node:test";
import vm from "node:vm";

const overlayPath = new URL(
  "../app/src/main/assets/extensions/addon-bridge/worker-overlay.js",
  import.meta.url,
);
const overlaySource = readFileSync(fileURLToPath(overlayPath), "utf8");
const xhrOverlaySource = readFileSync(
  fileURLToPath(
    new URL("../app/src/main/assets/extensions/addon-bridge/xhr-overlay.js", import.meta.url),
  ),
  "utf8",
);

const BASE_HREF = "https://lasthavens.com/play";
const GAME_HOST = "lasthavens.com";
const WORKER_URL = "https://lasthavens.com/game/emscripten.py";

class FakePort {
  constructor(label) {
    this.label = label;
    this.listeners = new Map();
    this.onmessage = null;
    this.posted = [];
    this.transfers = [];
    this.closed = false;
    this.started = false;
  }
  addEventListener(type, callback) {
    if (!this.listeners.has(type)) this.listeners.set(type, []);
    this.listeners.get(type).push(callback);
  }
  removeEventListener(type, callback) {
    const list = this.listeners.get(type);
    if (!list) return;
    const index = list.indexOf(callback);
    if (index !== -1) list.splice(index, 1);
  }
  postMessage(data, transfer) {
    this.posted.push(data);
    this.transfers.push(transfer || []);
  }
  start() {
    this.started = true;
  }
  close() {
    this.closed = true;
  }
  dispatch(data) {
    const event = { data: data };
    if (typeof this.onmessage === "function") this.onmessage(event);
    for (const callback of [...(this.listeners.get("message") || [])]) callback(event);
  }
}

class FakeMessageChannel {
  constructor() {
    if (FakeMessageChannel.failConstruction) {
      FakeMessageChannel.failConstruction = false;
      throw new Error("message channel construction failed");
    }
    this.port1 = new FakePort("port1");
    this.port2 = new FakePort("port2");
    FakeMessageChannel.instances.push(this);
  }
}
FakeMessageChannel.instances = [];

class FakeBlob {
  constructor(parts, options) {
    this.parts = parts;
    this.options = options;
  }
}

class FakeNativeWorker {
  constructor(url, options) {
    if (FakeNativeWorker.failConstruction) {
      FakeNativeWorker.failConstruction = false;
      throw new Error("native construction failed");
    }
    FakeNativeWorker.constructed.push(this);
    this.url = url;
    this.options = options;
    this.listeners = new Map();
    this.posted = [];
    this.terminated = false;
  }
  addEventListener(type, callback) {
    if (FakeNativeWorker.failListeners) {
      FakeNativeWorker.failListeners = false;
      throw new Error("listener registration failed");
    }
    if (!this.listeners.has(type)) this.listeners.set(type, []);
    this.listeners.get(type).push(callback);
  }
  removeEventListener(type, callback) {
    const list = this.listeners.get(type);
    if (!list) return;
    const index = list.indexOf(callback);
    if (index !== -1) list.splice(index, 1);
  }
  postMessage(data, transfer) {
    if (FakeNativeWorker.failPostMessage) {
      FakeNativeWorker.failPostMessage = false;
      throw new Error("worker boot transfer failed");
    }
    this.posted.push({ data: data, transfer: transfer });
  }
  terminate() {
    this.terminated = true;
  }
  dispatch(data) {
    const event = { data: data };
    for (const callback of [...(this.listeners.get("message") || [])]) callback(event);
  }
  dispatchError() {
    for (const callback of [...(this.listeners.get("error") || [])]) callback(new Error("worker error"));
  }
}
FakeNativeWorker.constructed = [];
FakeNativeWorker.failConstruction = false;
FakeNativeWorker.failListeners = false;
FakeNativeWorker.failPostMessage = false;

function base64Of(text) {
  return Buffer.from(text, "utf8").toString("base64");
}

function bytesBuffer(text) {
  const view = new TextEncoder().encode(text);
  const buffer = new ArrayBuffer(view.length);
  new Uint8Array(buffer).set(view);
  return buffer;
}

function indexBytes(text) {
  return new TextEncoder().encode(text);
}

function maskBufferFor(records) {
  const buffer = new Uint32Array(records.length * 4);
  for (let i = 0; i < records.length; i += 1) {
    const record = records[i];
    buffer.set([record.start, record.end, record.value, record.folderIndex ?? 0], i * 4);
  }
  return buffer.buffer;
}

function createPageContext({ withXhrCore = true, opfsBytes = new Uint8Array(0), sharedBuffers = false } = {}) {
  const state = {
    timers: [],
    timerId: 0,
    objectUrlsCreated: [],
    objectUrlsRevoked: [],
  };
  class TestURL extends URL {}
  TestURL.createObjectURL = (blob) => {
    state.objectUrlsCreated.push(blob);
    return "blob:https://lasthavens.com/fake-" + state.objectUrlsCreated.length;
  };
  TestURL.revokeObjectURL = (url) => {
    state.objectUrlsRevoked.push(url);
  };
  FakeMessageChannel.instances = [];
  FakeNativeWorker.constructed = [];
  let bridgePayload = { revision: "a".repeat(64), addons: [] };
  const bridge = {
    getBundle: () => bridgePayload,
    getState: () => ({ ready: true, error: null }),
  };
  const context = vm.createContext({
    URL: TestURL,
    TextDecoder,
    TextEncoder,
    Blob: FakeBlob,
    MessageChannel: FakeMessageChannel,
    atob,
    btoa,
    console,
    Worker: FakeNativeWorker,
    location: { href: BASE_HREF, hostname: GAME_HOST },
    setTimeout: (fn, ms) => {
      state.timerId += 1;
      state.timers.push({ id: state.timerId, fn: fn, ms: ms, cleared: false });
      return state.timerId;
    },
    clearTimeout: (id) => {
      for (const timer of state.timers) {
        if (timer.id === id) timer.cleared = true;
      }
    },
    Number,
    Math,
    Object,
    Array,
    String,
    JSON,
    RegExp,
    Error,
    Uint8Array,
    Uint32Array,
    ArrayBuffer,
    SharedArrayBuffer: sharedBuffers ? SharedArrayBuffer : undefined,
    __bridge: bridge,
    navigator: {
      hardwareConcurrency: 4,
      storage: {
        getDirectory: async () => ({
          getFileHandle: async (name) => {
            assert.equal(name, "blocks.idx");
            return { getFile: async () => ({
              size: opfsBytes.length,
              arrayBuffer: async () => opfsBytes.slice().buffer,
            }) };
          },
        }),
      },
    },
  });
  vm.runInContext("globalThis.__LASTHAVEN_ADDON_BRIDGE__ = __bridge;", context);
  if (withXhrCore) {
    vm.runInContext(xhrOverlaySource, context, { filename: "xhr-overlay.js" });
  }
  vm.runInContext(overlaySource, context, { filename: "worker-overlay.js" });
  const coreOut = context.__LHAddonWorkerOverlayCore;
  return {
    context,
    core: coreOut,
    state,
    constructed: FakeNativeWorker.constructed,
    channels: FakeMessageChannel.instances,
    setPayload: (payload) => {
      bridgePayload = payload;
    },
    getPayload: () => bridgePayload,
  };
}

const VALID_CONFIG = { baseHref: BASE_HREF };

function grantAdmission(workerPort) {
  for (const data of workerPort.posted) {
    if (data && data.type === "lhAddonAdmissionRequest") {
      const alreadyGranted = workerPort.posted.some(
        (entry) => entry && entry.type === "lhAddonAdmission" && entry.requestId === data.requestId,
      );
      if (!alreadyGranted) {
        workerPort.dispatch({ type: "lhAddonAdmission", requestId: data.requestId, granted: true });
      }
    }
  }
}

function createWorkerScopeContext({ importScriptsImpl, nativeXHR } = {}) {
  const scope = {
    imported: [],
    closed: false,
    posted: [],
    timers: [],
    onmessage: null,
    listeners: new Map(),
    location: { href: "blob:https://lasthavens.com/worker-uuid", origin: "https://lasthavens.com" },
    URL,
    Request,
    Response,
    Headers,
    fetch: async () => new Response("native"),
    addEventListener(type, callback) {
      if (!scope.listeners.has(type)) scope.listeners.set(type, []);
      scope.listeners.get(type).push(callback);
    },
    removeEventListener() {},
    dispatchEvent(event) {
      for (const callback of [...(scope.listeners.get(event.type) || [])]) callback(event);
      return true;
    },
    postMessage(data) {
      scope.posted.push(data);
    },
    close() {
      scope.closed = true;
    },
    importScripts: (...urls) => {
      if (importScriptsImpl) return importScriptsImpl(...urls);
      scope.imported.push(...urls);
    },
    receive(event) {
      if (scope.closed) return;
      if (event.type === "message" && typeof scope.onmessage === "function") scope.onmessage(event);
      for (const callback of [...(scope.listeners.get(event.type) || [])]) callback(event);
    },
  };
  if (nativeXHR) {
    scope.XMLHttpRequest = nativeXHR;
  }
  const context = vm.createContext({
    self: scope,
    URL,
    TextDecoder,
    TextEncoder,
    atob,
    btoa,
    setTimeout: (fn, ms) => {
      const timer = { id: scope.timers.length + 1, fn, ms, cleared: false };
      scope.timers.push(timer);
      if (ms === 0) fn();
      return timer.id;
    },
    clearTimeout: (id) => {
      const timer = scope.timers.find((entry) => entry.id === id);
      if (timer) timer.cleared = true;
    },
    Number,
    Math,
    Object,
    Array,
    String,
    JSON,
    RegExp,
    Error,
    Uint8Array,
    Uint32Array,
    ArrayBuffer,
    SharedArrayBuffer,
    decodeURIComponent,
    console,
  });
  return { scope, context };
}

function bootWorkerScope(core, { url = WORKER_URL, importScriptsImpl, nativeXHR } = {}) {
  const { scope, context } = createWorkerScopeContext({ importScriptsImpl, nativeXHR });
  const bootstrapSource = core.buildBootstrapSource(url);
  vm.runInContext(bootstrapSource, context, { filename: "bootstrap.js" });
  const channel = new FakeMessageChannel();
  function dispatchBoot(ports, mask = {}) {
    const bootData = Object.assign({ maskBuffer: new ArrayBuffer(0), indexSize: 0, enabledFolders: [], maskError: null }, mask);
    Object.defineProperty(bootData, "__lhBoot", { value: true, enumerable: true });
    scope.receive({
      type: "message",
      data: bootData,
      ports: ports === undefined ? [channel.port2] : ports,
    });
  }
  return { scope, context, workerPort: channel.port2, pagePort: channel.port1, dispatchBoot };
}

test("gate rejects wrong worker name", () => {
  const { core } = createPageContext();
  const decision = core.shouldInterceptWorker(WORKER_URL, { name: "other" }, VALID_CONFIG);
  assert.equal(decision.ok, false);
  assert.equal(decision.reason, "worker-name");
});

test("gate rejects module workers", () => {
  const { core } = createPageContext();
  const decision = core.shouldInterceptWorker(WORKER_URL, { name: "em-pthread", type: "module" }, VALID_CONFIG);
  assert.equal(decision.ok, false);
  assert.equal(decision.reason, "worker-type");
});

test("gate rejects missing options", () => {
  const { core } = createPageContext();
  const decision = core.shouldInterceptWorker(WORKER_URL, undefined, VALID_CONFIG);
  assert.equal(decision.ok, false);
  assert.equal(decision.reason, "worker-name");
});

test("gate rejects non-string and empty urls", () => {
  const { core } = createPageContext();
  assert.equal(core.shouldInterceptWorker(123, { name: "em-pthread" }, VALID_CONFIG).ok, false);
  assert.equal(core.shouldInterceptWorker("", { name: "em-pthread" }, VALID_CONFIG).reason, "url-type");
});

test("gate rejects blob and data urls", () => {
  const { core } = createPageContext();
  assert.equal(core.shouldInterceptWorker("blob:https://lasthavens.com/x", { name: "em-pthread" }, VALID_CONFIG).ok, false);
  assert.equal(core.shouldInterceptWorker("data:text/javascript,", { name: "em-pthread" }, VALID_CONFIG).ok, false);
});

test("gate rejects non-https schemes", () => {
  const { core } = createPageContext();
  const decision = core.shouldInterceptWorker("http://lasthavens.com/game/worker.js", { name: "em-pthread" }, VALID_CONFIG);
  assert.equal(decision.ok, false);
  assert.equal(decision.reason, "url-scheme");
});

test("gate rejects cross-origin workers", () => {
  const { core } = createPageContext();
  const decision = core.shouldInterceptWorker("https://cdn.example.com/game/worker.js", { name: "em-pthread" }, VALID_CONFIG);
  assert.equal(decision.ok, false);
  assert.equal(decision.reason, "url-origin");
});

test("gate rejects urls with credentials, query or hash", () => {
  const { core } = createPageContext();
  assert.equal(core.shouldInterceptWorker("https://user:pw@lasthavens.com/game/worker.js", { name: "em-pthread" }, VALID_CONFIG).ok, false);
  assert.equal(core.shouldInterceptWorker("https://lasthavens.com/game/worker.js?v=1", { name: "em-pthread" }, VALID_CONFIG).ok, false);
  assert.equal(core.shouldInterceptWorker("https://lasthavens.com/game/worker.js#frag", { name: "em-pthread" }, VALID_CONFIG).ok, false);
});

test("gate rejects path traversal, backslashes and control characters", () => {
  const { core } = createPageContext();
  assert.equal(core.shouldInterceptWorker("https://lasthavens.com/game/../secret.js", { name: "em-pthread" }, VALID_CONFIG).ok, false);
  assert.equal(core.shouldInterceptWorker("https://lasthavens.com/game/a\\b.js", { name: "em-pthread" }, VALID_CONFIG).ok, false);
  assert.equal(core.shouldInterceptWorker("https://lasthavens.com/game/a\u0000b.js", { name: "em-pthread" }, VALID_CONFIG).ok, false);
});

test("worker gate follows the XPI pthread substring rule", () => {
  const { core } = createPageContext();
  for (const name of ["em-pthread", "Emscripten-PTHREAD-2", "my-pthread-worker"]) {
    const decision = core.shouldInterceptWorker(WORKER_URL, { name }, VALID_CONFIG);
    assert.equal(decision.ok, true, name);
    assert.equal(decision.href, WORKER_URL);
  }
  for (const name of ["worker", "thread", ""]) {
    const decision = core.shouldInterceptWorker(WORKER_URL, { name }, VALID_CONFIG);
    assert.equal(decision.ok, false, name);
    assert.equal(decision.reason, "worker-name");
  }
});

test("worker gate accepts each validated same-origin pthread URL without pinning the first", () => {
  const { core } = createPageContext();
  const first = core.shouldInterceptWorker(WORKER_URL, { name: "em-pthread" }, VALID_CONFIG);
  const secondUrl = "https://lasthavens.com/game/secondary-worker.js";
  const second = core.shouldInterceptWorker(
    secondUrl,
    { name: "em-pthread-secondary" },
    VALID_CONFIG,
  );
  assert.equal(first.ok, true);
  assert.equal(second.ok, true);
  assert.equal(second.href, secondUrl);
});

test("runtime worker gate supports the alternate approved game origin only in its own page", () => {
  const { core } = createPageContext();
  const altUrl = "https://alt.lasthavens.com/game/emscripten.py";
  const decision = core.shouldInterceptWorker(altUrl, { name: "em-pthread" }, {
    baseHref: "https://alt.lasthavens.com/play",
  });
  assert.equal(decision.ok, true);
  assert.equal(decision.href, altUrl);
  assert.doesNotThrow(() => core.buildBootstrapSource(altUrl));

  const crossOrigin = core.shouldInterceptWorker(altUrl, { name: "em-pthread" }, {
    baseHref: BASE_HREF,
  });
  assert.equal(crossOrigin.ok, false);
  assert.equal(crossOrigin.reason, "url-origin");
});

test("gate accepts a validated same-origin classic pthread worker", () => {
  const { core } = createPageContext();
  const decision = core.shouldInterceptWorker(WORKER_URL, { name: "em-pthread" }, VALID_CONFIG);
  assert.equal(decision.ok, true);
  assert.equal(decision.href, WORKER_URL);
});

test("worker gate still rejects untrusted same-origin paths", () => {
  const { core } = createPageContext();
  const decision = core.shouldInterceptWorker(
    "https://lasthavens.com/game/../secret.js",
    { name: "em-pthread" },
    VALID_CONFIG,
  );
  assert.equal(decision.ok, false);
  assert.equal(decision.reason, "url-path");
});

test("manifest entry builder excludes game-provided folders and validates addon files", () => {
  const { core } = createPageContext();
  const payload = {
    revision: "a".repeat(64),
    addons: [
      { folder: "AlreadyBuiltIn", files: { "main.lua": base64Of("builtin") } },
      { folder: "CustomAddon", files: { "main.lua": base64Of("hello"), "CustomAddon.toc": base64Of("## Interface: 30300") } },
    ],
  };
  const manifest = "7\tInterface/AddOns/AlreadyBuiltIn/main.lua\n";
  const plan = core.buildManifestEntries(payload, manifest);
  assert.equal(plan.ok, true);
  assert.deepEqual(Array.from(plan.enabledFolders), ["CustomAddon"]);
  assert.deepEqual(
    Array.from(plan.entries, (entry) => ({
      path: String(entry.path),
      sizeBytes: Number(entry.sizeBytes),
    })),
    [
      { path: "Interface/AddOns/CustomAddon/main.lua", sizeBytes: 5 },
      { path: "Interface/AddOns/CustomAddon/CustomAddon.toc", sizeBytes: 19 },
    ],
  );
});

test("manifest entry builder rejects unsafe paths, malformed base64 and duplicate folders", () => {
  const { core } = createPageContext();
  assert.equal(
    core.buildManifestEntries({ addons: [{ folder: "Unsafe", files: { "../escape.lua": base64Of("x") } }] }, "").ok,
    false,
  );
  assert.equal(
    core.buildManifestEntries({ addons: [{ folder: "BadData", files: { "main.lua": "not-base64!" } }] }, "").ok,
    false,
  );
  assert.equal(
    core.buildManifestEntries({
      addons: [
        { folder: "Same", files: { "main.lua": base64Of("one") } },
        { folder: "same", files: { "next.lua": base64Of("two") } },
      ],
    }, "").ok,
    false,
  );
});

test("worker manifest validator rejects entries outside enabled folders and duplicate paths", () => {
  const { core } = createPageContext();
  assert.equal(core.validateManifestEntries([
    { path: "Interface/AddOns/Other/main.lua", sizeBytes: 1 },
  ], ["Enabled"]).ok, false);
  assert.equal(core.validateManifestEntries([
    { path: "Interface/AddOns/Enabled/main.lua", sizeBytes: 1 },
    { path: "Interface/AddOns/Enabled/main.lua", sizeBytes: 1 },
  ], ["Enabled"]).ok, false);
  const valid = core.validateManifestEntries([
    { path: "Interface/AddOns/Enabled/main.lua", sizeBytes: 1 },
  ], ["Enabled"]);
  assert.equal(valid.ok, true);
  assert.equal(Object.isFrozen(valid.entries), true);
});

test("manifest appender adds size/path records without duplicating an existing addon folder", () => {
  const { core } = createPageContext();
  const entries = [
    { path: "Interface/AddOns/Enabled/main.lua", sizeBytes: 5 },
    { path: "Interface/AddOns/AlreadyBuiltIn/main.lua", sizeBytes: 7 },
  ];
  const patched = core.appendAddonManifest(
    "1\tInterface/FrameXML/FrameXML.lua\n7\tInterface/AddOns/AlreadyBuiltIn/main.lua\n",
    entries,
  );
  assert.equal(
    patched,
    "1\tInterface/FrameXML/FrameXML.lua\n7\tInterface/AddOns/AlreadyBuiltIn/main.lua\n5\tInterface/AddOns/Enabled/main.lua\n",
  );
  assert.equal(
    core.appendAddonManifest(
      "7\tInterface/AddOns/AlreadyBuiltIn/main.lua\n",
      entries,
    ),
    "7\tInterface/AddOns/AlreadyBuiltIn/main.lua\n5\tInterface/AddOns/Enabled/main.lua\n",
  );
});

test("page Worker wrapper passes non-target workers through untouched", () => {
  const { context, constructed } = createPageContext();
  vm.runInContext(`
    new Worker("https://cdn.example.com/game/other.js", { name: "em-pthread" });
    new Worker(${JSON.stringify(WORKER_URL)}, { name: "plain-worker" });
    new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread", type: "module" });
  `, context);
  assert.equal(constructed.length, 3);
  for (const worker of constructed) {
    assert.ok(!worker.url.startsWith("blob:"));
  }
});

test("page Worker wrapper intercepts all validated pthread workers and preserves options", () => {
  const { context, constructed } = createPageContext();
  vm.runInContext(`
    new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });
    new Worker("https://lasthavens.com/game/other-worker.js", {
      name: "Emscripten-PTHREAD-2",
      credentials: "include",
    });
  `, context);
  assert.equal(constructed.length, 2);
  assert.ok(constructed[0].url.startsWith("blob:"));
  assert.ok(constructed[1].url.startsWith("blob:"));
  assert.equal(constructed[1].options.credentials, "include");
});

test("page Worker wrapper resolves URL objects like the reference XPI", () => {
  const { context, constructed } = createPageContext();
  vm.runInContext(`
    new Worker(new URL(${JSON.stringify(WORKER_URL)}), { name: "em-pthread" });
  `, context);
  assert.equal(constructed.length, 1);
  assert.ok(constructed[0].url.startsWith("blob:"));
  assert.equal(constructed[0].options.name, "em-pthread");
});

test("intercepted worker bootstraps through a Blob with the exact original url", async () => {
  const { context, constructed, state } = createPageContext();
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  assert.equal(constructed.length, 1);
  const worker = constructed[0];
  for (let attempt = 0; attempt < 20 && worker.posted.length === 0; attempt += 1) {
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
  assert.equal(worker.posted.length, 1, "worker boot message should be posted");
  assert.ok(worker.url.startsWith("blob:"));
  assert.equal(worker.options.name, "em-pthread");
  const blob = state.objectUrlsCreated[0];
  assert.ok(blob instanceof FakeBlob);
  const source = blob.parts.join("");
  assert.ok(source.includes("importScripts(originalUrl)"));
  assert.ok(source.includes("installAddonManifestFetch"));
  assert.ok(source.includes("validateManifestEntries"));
  assert.ok(source.includes("MAX_MANIFEST_TEXT_BYTES"));
  assert.ok(source.includes(JSON.stringify(WORKER_URL)));
  assert.ok(!source.includes("eval("));
  const bootMessage = worker.posted[0];
  assert.equal(bootMessage.data.__lhBoot, true);
  assert.equal(bootMessage.transfer.length, 2);
  assert.ok(bootMessage.transfer[0] instanceof FakePort);
  assert.ok(bootMessage.transfer[1] instanceof ArrayBuffer);
});

test("native Worker constructor failure cleans up the blob url, both ports and leaves no slot", () => {
  const page = createPageContext();
  FakeNativeWorker.failConstruction = true;
  let thrown = null;
  try {
    vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, page.context);
  } catch (error) {
    thrown = error;
  }
  assert.ok(thrown, "the original constructor exception must propagate");
  assert.equal(thrown.message, "native construction failed");
  assert.equal(page.state.objectUrlsCreated.length, 1);
  assert.equal(page.state.objectUrlsRevoked.length, 1, "the blob url must be revoked exactly once");
  assert.equal(page.constructed.length, 0, "no native worker must remain");
  assert.equal(page.channels.length, 1);
  assert.equal(page.channels[0].port1.closed, true);
  assert.equal(page.channels[0].port2.closed, true);
  assert.ok(page.state.timers.every((timer) => timer.cleared), "no boot timer may remain");
  assert.equal(page.core.workerRequestPressure().granted, 0);
  const next = new page.context.Worker(WORKER_URL, { name: "em-pthread" });
  assert.equal(page.constructed.length, 1, "a later worker must still construct and keep its slot");
  assert.ok(next);
});

test("listener registration failure tears down, closes both ports and terminates the worker", () => {
  const page = createPageContext();
  FakeNativeWorker.failListeners = true;
  let thrown = null;
  try {
    vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, page.context);
  } catch (error) {
    thrown = error;
  }
  assert.ok(thrown, "the original listener-registration exception must propagate");
  assert.equal(thrown.message, "listener registration failed");
  assert.equal(page.state.objectUrlsCreated.length, 1);
  assert.equal(page.state.objectUrlsRevoked.length, 1, "the blob url must be revoked exactly once");
  assert.equal(page.constructed.length, 1);
  assert.equal(page.constructed[0].terminated, true);
  assert.equal(page.channels[0].port1.closed, true);
  assert.equal(page.channels[0].port2.closed, true);
  assert.ok(page.state.timers.every((timer) => timer.cleared), "no boot timer may remain");
  const next = new page.context.Worker(WORKER_URL, { name: "em-pthread" });
  assert.equal(page.constructed.length, 2, "a later worker must still construct and keep its slot");
  assert.ok(next);
});

test("MessageChannel construction failure revokes the blob url and propagates the exception", () => {
  const page = createPageContext();
  FakeMessageChannel.failConstruction = true;
  let thrown = null;
  try {
    vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, page.context);
  } catch (error) {
    thrown = error;
  }
  assert.ok(thrown, "the original MessageChannel exception must propagate");
  assert.equal(thrown.message, "message channel construction failed");
  assert.equal(page.state.objectUrlsCreated.length, 1);
  assert.equal(page.state.objectUrlsRevoked.length, 1, "the blob url must be revoked exactly once");
  assert.equal(page.constructed.length, 0);
  assert.equal(page.channels.length, 0);
});

test("boot timeout closes the undelivered far port alongside the near port", () => {
  const page = createPageContext();
  new page.context.Worker(WORKER_URL, { name: "em-pthread" });
  assert.equal(page.constructed[0].posted.length, 0, "no boot message must have been transferred yet");
  page.state.timers.find((timer) => timer.ms === 20000).fn();
  assert.equal(page.channels[0].port1.closed, true);
  assert.equal(page.channels[0].port2.closed, true, "the undelivered far port must be closed");
  assert.equal(page.state.objectUrlsRevoked.length, 1);
});

test("boot postMessage failure closes both ports because the far port was never transferred", async () => {
  const page = createPageContext();
  FakeNativeWorker.failPostMessage = true;
  new page.context.Worker(WORKER_URL, { name: "em-pthread" });
  await new Promise(setImmediate);
  await new Promise(setImmediate);
  assert.equal(page.constructed.length, 1);
  assert.equal(page.constructed[0].posted.length, 0);
  assert.equal(page.constructed[0].terminated, true);
  assert.equal(page.channels[0].port1.closed, true);
  assert.equal(page.channels[0].port2.closed, true);
  assert.equal(page.state.objectUrlsRevoked.length, 1);
  assert.ok(page.state.timers.every((timer) => timer.cleared), "boot timer must be cleared");
  assert.equal(page.core.workerRequestPressure().granted, 0);
});

test("boot timeout terminates the worker, revokes the url and frees the registry slot", () => {
  const { context, constructed, state } = createPageContext();
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  const worker = constructed[0];
  const timer = state.timers.find((entry) => entry.ms === 20000);
  assert.ok(timer, "boot timeout scheduled");
  assert.equal(state.objectUrlsRevoked.length, 0);
  timer.fn();
  assert.equal(worker.terminated, true);
  assert.equal(state.objectUrlsRevoked.length, 1);
  assert.equal(state.objectUrlsRevoked[0], worker.url);
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  assert.equal(constructed.length, 2);
});

test("ready signal clears the boot timer and revokes the object url", () => {
  const { context, constructed, state, channels } = createPageContext();
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  const worker = constructed[0];
  const pagePort = channels[0].port1;
  pagePort.dispatch({ __lhReady: true });
  const timer = state.timers.find((entry) => entry.ms === 20000);
  assert.equal(timer.cleared, true);
  assert.equal(state.objectUrlsRevoked.length, 1);
  assert.equal(worker.terminated, false);
});

test("failure signal terminates the worker and cleans up", () => {
  const { context, constructed, state, channels } = createPageContext();
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  const worker = constructed[0];
  channels[0].port1.dispatch({ type: "lhWorkerFailed", stage: "queue-overflow" });
  assert.equal(worker.terminated, true);
  assert.equal(state.objectUrlsRevoked.length, 1);
  const timer = state.timers.find((entry) => entry.ms === 20000);
  assert.equal(timer.cleared, true);
});

test("worker error event terminates and cleans up", () => {
  const { context, constructed, state } = createPageContext();
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  const worker = constructed[0];
  worker.dispatchError();
  assert.equal(worker.terminated, true);
  assert.equal(state.objectUrlsRevoked.length, 1);
});

test("terminate override cleans up and still terminates natively", () => {
  const { context, constructed, state } = createPageContext();
  vm.runInContext(`globalThis.__w = new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  const worker = constructed[0];
  vm.runInContext("__w.terminate();", context);
  assert.equal(worker.terminated, true);
  assert.equal(state.objectUrlsRevoked.length, 1);
});

test("worker count cap allows 512 intercepted workers and rejects the 513th", () => {
  const { context, core, constructed } = createPageContext();
  assert.equal(core.MAX_INTERCEPTED_WORKERS, 512);
  vm.runInContext(`
    for (let i = 0; i < 512; i += 1) {
      new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });
    }
  `, context);
  assert.equal(constructed.length, 512);
  assert.throws(() => {
    vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  }, /lh-worker-cap-reached/);
  assert.equal(constructed.length, 512, "the rejected worker must not reach the native constructor");
});

test("native workers do not consume intercepted worker slots", () => {
  const { context, constructed } = createPageContext();
  vm.runInContext(`
    for (let i = 0; i < 10; i += 1) {
      new Worker("https://lasthavens.com/game/worker" + i + ".js", { name: "other" });
    }
    new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });
  `, context);
  assert.equal(constructed.length, 11);
});

test("page serves addon GET file requests from the bridge payload", () => {
  const { context, core, getPayload, setPayload } = createPageContext();
  const xhrCore = vm.runInContext("globalThis.__LHAddonXhrOverlayCore", context);
  setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "main.lua": base64Of("hello addon") } }] });
  const response = core.serveWorkerFileRequest(
    getPayload(),
    { requestId: "r1", method: "GET", path: "/game/Interface/AddOns/Foo/main.lua" },
    xhrCore,
  );
  assert.equal(response.status, 200);
  assert.ok(response.headers.toLowerCase().includes("content-type: text/plain"));
  assert.match(response.headers, /content-length: 11/i);
  assert.ok(response.bytes instanceof ArrayBuffer);
  assert.equal(Buffer.from(response.bytes).toString("utf8"), "hello addon");
});

test("worker file responses transfer binary buffers instead of base64 strings", () => {
  const { context, core, getPayload, setPayload } = createPageContext();
  const xhrCore = vm.runInContext("globalThis.__LHAddonXhrOverlayCore", context);
  const fileBytes = "x".repeat(3072);
  setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "main.lua": base64Of(fileBytes) } }] });
  const first = core.serveWorkerFileRequest(
    getPayload(),
    { requestId: "r1", method: "GET", path: "/game/Interface/AddOns/Foo/main.lua" },
    xhrCore,
  );
  const second = core.serveWorkerFileRequest(
    getPayload(),
    { requestId: "r2", method: "GET", path: "/game/Interface/AddOns/Foo/main.lua" },
    xhrCore,
  );
  assert.ok(first.bytes instanceof ArrayBuffer);
  assert.equal(first.bytes.byteLength, 3072);
  assert.equal(Buffer.from(first.bytes).toString("utf8"), fileBytes);
  assert.notEqual(first.bytes, second.bytes, "each response must own a fresh transferable buffer");
  assert.equal(new TextDecoder().decode(second.bytes), fileBytes);
  const encodedLength = Buffer.from(fileBytes, "utf8").toString("base64").length;
  assert.equal(encodedLength, 4096);
  assert.ok(first.bytes.byteLength < encodedLength, "binary transfer must beat base64 on wire size");
});

test("page serves HEAD without body", () => {
  const { context, core, getPayload, setPayload } = createPageContext();
  const xhrCore = vm.runInContext("globalThis.__LHAddonXhrOverlayCore", context);
  setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "main.lua": base64Of("hello") } }] });
  const response = core.serveWorkerFileRequest(
    getPayload(),
    { requestId: "r1", method: "HEAD", path: "/game/Interface/AddOns/Foo/main.lua" },
    xhrCore,
  );
  assert.equal(response.status, 200);
  assert.equal(response.bytes, null);
  assert.match(response.headers, /content-length: 5/i);
});

test("page serves block slice requests with content-range", () => {
  const { context, core, getPayload, setPayload } = createPageContext();
  const xhrCore = vm.runInContext("globalThis.__LHAddonXhrOverlayCore", context);
  setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "data.bin": base64Of("0123456789ABCDEF") } }] });
  const response = core.serveWorkerFileRequest(
    getPayload(),
    { requestId: "r1", method: "GET", path: "/blocks/Interface/AddOns/Foo/data.bin-1024-0-8k.bin" },
    xhrCore,
  );
  assert.equal(response.status, 206);
  assert.match(response.headers, /content-range: bytes 0-15\/16/);
});

test("page rejects unsupported methods on addon routes with 405", () => {
  const { core } = createPageContext();
  const response = core.serveWorkerFileRequest(
    { revision: "a".repeat(64), addons: [] },
    { requestId: "r1", method: "POST", path: "/game/Interface/AddOns/Foo/main.lua" },
    null,
  );
  assert.equal(response.status, 405);
});

test("page fails closed on non-addon, traversal, blizzard and missing paths", () => {
  const { context, core, setPayload } = createPageContext();
  const xhrCore = vm.runInContext("globalThis.__LHAddonXhrOverlayCore", context);
  const payload = { revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "main.lua": base64Of("x") } }] };
  setPayload(payload);
  const cases = [
    "/game/scripts/main.lua",
    "/game/Interface/AddOns/../Foo/main.lua",
    "/game/Interface/AddOns/blizzard_ui/main.lua",
    "/game/Interface/AddOns/Bar/main.lua",
    "/game/Interface/AddOns/Foo/missing.lua",
    "/elsewhere/Interface/AddOns/Foo/main.lua",
  ];
  for (const path of cases) {
    const response = core.serveWorkerFileRequest(
      payload,
      { requestId: "r1", method: "GET", path: path },
      xhrCore,
    );
    assert.equal(response.status, 404, "expected 404 for " + path);
  }
});

test("page fails closed on oversized or invalid base64 payloads", () => {
  const { context, core } = createPageContext();
  const xhrCore = vm.runInContext("globalThis.__LHAddonXhrOverlayCore", context);
  const oversized = { revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "big.bin": "A".repeat(12 * 1024 * 1024) } }] };
  let response = core.serveWorkerFileRequest(
    oversized,
    { requestId: "r1", method: "GET", path: "/game/Interface/AddOns/Foo/big.bin" },
    xhrCore,
  );
  assert.equal(response.status, 404);
  const invalid = { revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "bad.bin": "not+base64!!" } }] };
  response = core.serveWorkerFileRequest(
    invalid,
    { requestId: "r1", method: "GET", path: "/game/Interface/AddOns/Foo/bad.bin" },
    null,
  );
  assert.equal(response.status, 404);
});

test("page 416s block requests beyond the file size", () => {
  const { context, core } = createPageContext();
  const xhrCore = vm.runInContext("globalThis.__LHAddonXhrOverlayCore", context);
  const payload = { revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "data.bin": base64Of("tiny") } }] };
  const response = core.serveWorkerFileRequest(
    payload,
    { requestId: "r1", method: "GET", path: "/blocks/Interface/AddOns/Foo/data.bin-1024-999-8k.bin" },
    xhrCore,
  );
  assert.equal(response.status, 416);
});

test("page reuses the xhr overlay core resolveRoute when available", () => {
  const { context, core, getPayload, setPayload } = createPageContext();
  setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "main.toc": base64Of("toc") } }] });
  const xhrCore = vm.runInContext("globalThis.__LHAddonXhrOverlayCore", context);
  assert.ok(xhrCore, "xhr core exported");
  const response = core.serveWorkerFileRequest(
    getPayload(),
    { requestId: "r1", method: "GET", path: "/game/Interface/AddOns/Foo/main.toc" },
    xhrCore,
  );
  assert.equal(response.status, 200);
  assert.equal(Buffer.from(response.bytes).toString("utf8"), "toc");
});

test("bootstrap installs the forwarder, imports the original url, signals ready", () => {
  const { core } = createPageContext();
  const { scope, context, workerPort, dispatchBoot } = bootWorkerScope(core, {
    importScriptsImpl: (url) => {
      scope.imported.push(url);
      scope.onmessage = (event) => {
        scope.received = scope.received || [];
        scope.received.push(event.data);
      };
    },
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  assert.equal(scope.imported.length, 1);
  assert.equal(scope.imported[0], WORKER_URL);
  const ready = workerPort.posted.find((data) => data && data.__lhReady === true);
  assert.ok(ready, "ready signal posted");
  assert.equal(vm.runInContext("typeof self.XMLHttpRequest", context), "function");
  assert.equal(vm.runInContext("self.XMLHttpRequest.name", context), "OverlayXMLHttpRequest");
});

test("bootstrap queues pre-boot messages and delivers them after boot", () => {
  const { core } = createPageContext();
  const { scope, context, dispatchBoot } = bootWorkerScope(core, {
    importScriptsImpl: (url) => {
      scope.imported.push(url);
      scope.onmessage = (event) => {
        scope.received = scope.received || [];
        scope.received.push(event.data);
      };
    },
  });
  for (let i = 0; i < 5; i += 1) {
    scope.receive({ type: "message", data: "pre-" + i, ports: [] });
  }
  dispatchBoot();
  assert.deepEqual(scope.received, ["pre-0", "pre-1", "pre-2", "pre-3", "pre-4"]);
  scope.receive({ type: "message", data: "late-game-message", ports: [] });
  assert.deepEqual(scope.received, ["pre-0", "pre-1", "pre-2", "pre-3", "pre-4", "late-game-message"]);
});

test("bootstrap fails closed on pre-boot queue overflow", () => {
  const { core } = createPageContext();
  const { scope, workerPort, dispatchBoot } = bootWorkerScope(core);
  for (let i = 0; i < 65; i += 1) {
    scope.receive({ type: "message", data: "msg-" + i, ports: [] });
  }
  assert.equal(scope.closed, true);
  dispatchBoot();
  assert.equal(workerPort.posted.find((data) => data && data.__lhReady === true), undefined);
  const failure = scope.posted.find((data) => data && data.type === "lhWorkerFailed");
  assert.ok(failure);
  assert.equal(failure.stage, "queue-overflow");
});

test("bootstrap fails closed when importScripts throws", () => {
  const { core } = createPageContext();
  const { scope, workerPort, dispatchBoot } = bootWorkerScope(core, {
    importScriptsImpl: () => {
      throw new Error("network blocked");
    },
  });
  dispatchBoot();
  assert.equal(scope.closed, true);
  const failure = workerPort.posted.find((data) => data && data.type === "lhWorkerFailed");
  assert.ok(failure);
  assert.equal(failure.stage, "import-scripts");
});

test("bootstrap fails closed when the boot message has no port", () => {
  const { core } = createPageContext();
  const { scope, dispatchBoot } = bootWorkerScope(core);
  dispatchBoot([]);
  assert.equal(scope.closed, true);
});

test("worker XHR forwarder intercepts addon routes and serves page responses", () => {
  const { core } = createPageContext();
  const { context, workerPort, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const xhr = vm.runInContext(`
    (function () {
      var request = new self.XMLHttpRequest();
      request.open("GET", "https://lasthavens.com/game/Interface/AddOns/Foo/main.lua", true);
      request.send();
      return request;
    })()
  `, context);
  grantAdmission(workerPort);
  const requestPosted = workerPort.posted.find((data) => data && data.type === "lhAddonRequest");
  assert.ok(requestPosted, "request forwarded to page");
  assert.equal(requestPosted.path, "game/Interface/AddOns/Foo/main.lua");
  assert.equal(requestPosted.method, "GET");
  workerPort.dispatch({
    type: "lhAddonResponse",
    requestId: requestPosted.requestId,
    status: 200,
    statusText: "OK",
    headers: "Content-Type: text/plain\r\nContent-Length: 5",
    byteLength: 5,
    bytes: bytesBuffer("hello"),
  });
  assert.equal(xhr.readyState, 4);
  assert.equal(xhr.status, 200);
  assert.equal(xhr.responseText, "hello");
  assert.equal(xhr.getResponseHeader("Content-Type"), "text/plain");
});

test("worker XHR fail-closes on malformed, oversized or metadata-mismatched binary responses", () => {
  const { core } = createPageContext();
  const { context, workerPort, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const exchange = (respondWith) => {
    const xhr = vm.runInContext(`
      (function () {
        var request = new self.XMLHttpRequest();
        request.open("GET", "https://lasthavens.com/game/Interface/AddOns/Foo/main.lua", true);
        request.send();
        return request;
      })()
    `, context);
    grantAdmission(workerPort);
    const request = workerPort.posted.filter((data) => data && data.type === "lhAddonRequest").at(-1);
    assert.ok(request, "request must be forwarded");
    workerPort.dispatch(Object.assign({
      type: "lhAddonResponse",
      requestId: request.requestId,
      status: 200,
      statusText: "OK",
      headers: "content-type: text/plain",
    }, respondWith));
    return xhr;
  };
  const malformed = exchange({ byteLength: 5, bytes: "not a buffer" });
  assert.equal(malformed.status, 404);
  assert.equal(malformed.responseText, "");
  const oversized = exchange({ byteLength: 8 * 1024 * 1024 + 1, bytes: new ArrayBuffer(8 * 1024 * 1024 + 1) });
  assert.equal(oversized.status, 404);
  const mismatched = exchange({ byteLength: 4, bytes: bytesBuffer("hello") });
  assert.equal(mismatched.status, 404);
  const missingLength = exchange({ bytes: bytesBuffer("hello") });
  assert.equal(missingLength.status, 404);
  const mismatchedEmpty = exchange({ byteLength: 1, bytes: null });
  assert.equal(mismatchedEmpty.status, 404);
  const exactLimit = exchange({ byteLength: 8 * 1024 * 1024, bytes: new ArrayBuffer(8 * 1024 * 1024) });
  assert.equal(exactLimit.status, 200);
});

test("worker XHR forwarder passes non-addon routes through to the native worker XHR", () => {
  const { core } = createPageContext();
  const { context, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open(method, url) {
        this.opened = { method, url };
      }
      send() {
        this.sent = true;
      }
    },
  });
  dispatchBoot();
  const xhr = vm.runInContext(`
    (function () {
      var request = new self.XMLHttpRequest();
      request.open("GET", "https://lasthavens.com/game/data.txt", true);
      request.send();
      return request;
    })()
  `, context);
  assert.ok(xhr.__lhState, "overlay facade used");
  assert.equal(xhr.__lhState.intercepted, false);
  assert.ok(xhr.__lhState.native, "native worker XHR used");
  assert.equal(xhr.__lhState.native.sent, true);
});

test("worker XHR forwarder fail-closes sync requests on addon routes", () => {
  const { core } = createPageContext();
  const { context, workerPort, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const xhr = vm.runInContext(`
    (function () {
      var request = new self.XMLHttpRequest();
      request.open("GET", "https://lasthavens.com/game/Interface/AddOns/Foo/main.lua", false);
      request.send();
      return request;
    })()
  `, context);
  assert.equal(xhr.status, 404);
  assert.equal(workerPort.posted.filter((data) => data && data.type === "lhAddonRequest").length, 0);
});

test("worker XHR forwarder fail-closes unsupported methods on addon routes", () => {
  const { core } = createPageContext();
  const { context, workerPort, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const xhr = vm.runInContext(`
    (function () {
      var request = new self.XMLHttpRequest();
      request.open("POST", "https://lasthavens.com/game/Interface/AddOns/Foo/main.lua", true);
      request.send("{}");
      return request;
    })()
  `, context);
  assert.equal(xhr.status, 405);
  assert.equal(workerPort.posted.filter((data) => data && data.type === "lhAddonRequest").length, 0);
});

test("worker XHR forwarder bounds concurrent inflight requests", () => {
  const { core } = createPageContext();
  const { context, workerPort, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const statuses = vm.runInContext(`
    (function () {
      var statuses = [];
      for (var i = 0; i < 5; i += 1) {
        var request = new self.XMLHttpRequest();
        request.open("GET", "https://lasthavens.com/game/Interface/AddOns/Foo/main.lua", true);
        request.send();
        statuses.push(request.status);
      }
      return statuses;
    })()
  `, context);
  assert.equal(statuses.filter((status) => status === 0).length, 4);
  assert.equal(statuses[4], 503);
  assert.equal(workerPort.posted.filter((data) => data && data.type === "lhAddonAdmissionRequest").length, 4);
});

test("bootstrap wraps the loader's global wasmImports assignment and masks only guarded reads", () => {
  const { core } = createPageContext();
  const { scope, context, dispatchBoot } = bootWorkerScope(core, {
    importScriptsImpl: (url) => {
      scope.imported.push(url);
      scope.assignCalls = 0;
      scope.reads = [];
      scope.assignWasmImports = function () {
        scope.assignCalls += 1;
        scope.wasmImports = {
          WebVfsStoreIo: function (file, write, offset, count) {
            scope.reads.push({ file: file, write: write, offset: offset, count: count });
          },
          HEAPU8: scope.heap || (scope.heap = new Uint8Array(16)),
        };
      };
    },
  });
  dispatchBoot(undefined, {
    indexSize: 16,
    enabledFolders: ["Foo"],
    maskBuffer: maskBufferFor([
      { start: 2, end: 4, value: 48 },
      { start: 8, end: 9, value: 35 },
    ]),
  });
  vm.runInContext(`
    (function () {
      self.assignWasmImports();
      var imports = self.wasmImports;
      imports.WebVfsStoreIo(1, false, 0, 12);
      imports.WebVfsStoreIo(1, true, 0, 12);
      imports.WebVfsStoreIo(2, false, 0, 12);
    })()
  `, context);
  assert.equal(vm.runInContext("self.assignCalls", context), 1);
  assert.equal(vm.runInContext("self.reads.length", context), 3);
  const heap = vm.runInContext("Array.from(self.heap)", context);
  assert.equal(heap[2], 48);
  assert.equal(heap[3], 48);
  assert.equal(heap[8], 35);
  assert.equal(heap[0], 0);
  assert.equal(heap[4], 0);
  assert.equal(vm.runInContext("self.wasmImports.WebVfsStoreIo.__lhMasked", context), true);
});

test("wrapAssignWasmImports rejects non-function or already-wrapped targets", () => {
  const { core } = createPageContext();
  assert.equal(core.wrapAssignWasmImports(null, null), false);
  assert.equal(core.wrapAssignWasmImports({}, null), false);
  const scope = { assignWasmImports: function () {} };
  assert.equal(core.wrapAssignWasmImports(scope, () => []), true);
  assert.equal(scope.assignWasmImports.__lhWrapped, true);
  assert.equal(core.wrapAssignWasmImports(scope, () => []), false);
});

test("maskWebVfsStoreIo guards types, ranges and heap bounds", () => {
  const { core } = createPageContext();
  assert.equal(core.maskWebVfsStoreIo(null, []), false);
  assert.equal(core.maskWebVfsStoreIo({}, []), false);
  assert.equal(core.maskWebVfsStoreIo({ WebVfsStoreIo: 42 }, []), false);
  const heap = new Uint8Array(16);
  const imports = { WebVfsStoreIo: function () {}, HEAPU8: heap };
  const records = new Uint32Array([2, 6, 48, 0]);
  assert.equal(core.maskWebVfsStoreIo(imports, records), true);
  assert.equal(imports.WebVfsStoreIo.__lhMasked, true);
  imports.WebVfsStoreIo(1, false, 0, 8);
  assert.equal(heap[2], 48);
  assert.equal(heap[3], 48);
  assert.equal(heap[4], 48);
  assert.equal(heap[5], 48);
  assert.equal(heap[0], 0);
  assert.equal(heap[6], 0);
  assert.equal(core.maskWebVfsStoreIo(imports, records), false);
});

test("maskWebVfsStoreIo skips writes, other files and out-of-bounds reads", () => {
  const { core } = createPageContext();
  const heap = new Uint8Array(16);
  const imports = { WebVfsStoreIo: function () {}, HEAPU8: heap };
  const records = new Uint32Array([0, 16, 48, 0]);
  core.maskWebVfsStoreIo(imports, records);
  imports.WebVfsStoreIo(1, true, 0, 16);
  assert.ok(heap.every((byte) => byte === 0));
  imports.WebVfsStoreIo(2, false, 0, 16);
  assert.ok(heap.every((byte) => byte === 0));
  imports.WebVfsStoreIo(1, false, 8, 999);
  assert.ok(heap.every((byte) => byte === 0));
  imports.WebVfsStoreIo(1, false, -1, 4);
  assert.ok(heap.every((byte) => byte === 0));
  imports.WebVfsStoreIo(1, false, 1.5, 4);
  assert.ok(heap.every((byte) => byte === 0));
});

test("maskReadSpan preserves byte positions and only fills intersections", () => {
  const { core } = createPageContext();
  const heap = new Uint8Array(20);
  for (let i = 0; i < heap.length; i += 1) heap[i] = 0xAA;
  const records = new Uint32Array([2, 6, 48, 0, 10, 18, 35, 0]);
  const written = core.maskReadSpan(heap, 0, 20, records);
  assert.equal(written, 12);
  for (let i = 0; i < heap.length; i += 1) {
    if (i >= 2 && i < 6) {
      assert.equal(heap[i], 48, "position " + i);
    } else if (i >= 10 && i < 18) {
      assert.equal(heap[i], 35, "position " + i);
    } else {
      assert.equal(heap[i], 0xAA, "position " + i);
    }
  }
});

test("maskReadSpan rejects invalid heaps, offsets and counts", () => {
  const { core } = createPageContext();
  const heap = new Uint8Array(8);
  const records = new Uint32Array([0, 4, 48, 0]);
  assert.equal(core.maskReadSpan(null, 0, 4, records), -1);
  assert.equal(core.maskReadSpan("nope", 0, 4, records), -1);
  assert.equal(core.maskReadSpan(heap, -1, 4, records), -1);
  assert.equal(core.maskReadSpan(heap, 0, -1, records), -1);
  assert.equal(core.maskReadSpan(heap, 0, 1.5, records), -1);
  assert.equal(core.maskReadSpan(heap, 0, 9, records), -1);
  assert.equal(core.maskReadSpan(heap, 0, 4, null), 0);
});

test("maskReadSpan fills overlapping masked records", () => {
  const { core } = createPageContext();
  const heap = new Uint8Array(10);
  const records = new Uint32Array([0, 4, 48, 0, 4, 8, 35, 0]);
  const written = core.maskReadSpan(heap, 2, 4, records);
  assert.equal(written, 4);
  assert.deepEqual(Array.from(heap.subarray(0, 8)), [0, 0, 48, 48, 35, 35, 0, 0]);
});


test("blocks.idx parser masks column two digits and first byte of enabled addon path", () => {
  const { core } = createPageContext();
  const row = "fïle\t12345\tkind\tmeta\tInterface/AddOns/Foo/main.lua\r\n";
  const other = "file\t9\tkind\tmeta\tInterface/AddOns/Other/main.lua\n";
  const bytes = indexBytes(row + other);
  const snapshot = Array.from(bytes);
  const result = core.parseBlocksIndex(bytes, ["Foo"]);
  assert.equal(result.ok, true);
  assert.equal(result.records.length, 2);
  const digitStart = new TextEncoder().encode("fïle\t").length;
  const pathStart = new TextEncoder().encode("fïle\t12345\tkind\tmeta\t").length;
  assert.deepEqual(Array.from(result.records, ({ start, end, value }) => ({ start, end, value })), [
    { start: digitStart, end: digitStart + 5, value: 48 },
    { start: pathStart, end: pathStart + 1, value: 35 },
  ]);
  assert.equal(result.indexSize, bytes.length);
  assert.deepEqual(Array.from(bytes), snapshot, "the persistent index input is never mutated");
});

test("blocks.idx parser computes UTF-8 offsets and handles CRLF", () => {
  const { core } = createPageContext();
  const row = "ïle\t7\tkind\tmeta\tInterface/AddOns/Foo/é.lua\r\n";
  const bytes = indexBytes(row);
  const result = core.parseBlocksIndex(bytes, ["Foo"]);
  assert.equal(result.ok, true);
  assert.equal(result.records[0].start, new TextEncoder().encode("ïle\t").length);
  assert.equal(result.records[1].start, new TextEncoder().encode("ïle\t7\tkind\tmeta\t").length);
});

test("blocks.idx parser ignores non-enabled addon folders and non-addon rows", () => {
  const { core } = createPageContext();
  const bytes = indexBytes(
    "file\t12\tkind\tmeta\tInterface/AddOns/Other/main.lua\n" +
    "file\t34\tkind\tmeta\tInterface/Other/Foo/main.lua\n",
  );
  const result = core.parseBlocksIndex(bytes, ["Foo"]);
  assert.equal(result.ok, true);
  assert.equal(result.records.length, 0);
});

test("blocks.idx parser rejects malformed rows and invalid numeric mask fields", () => {
  const { core } = createPageContext();
  assert.equal(core.parseBlocksIndex(indexBytes("a\t1\t2\t3\n"), ["Foo"]).stage, "record-columns");
  assert.equal(core.parseBlocksIndex(indexBytes("a\t-1\tc\td\tInterface/AddOns/Foo/a\n"), ["Foo"]).stage, "record-numbers");
  assert.equal(core.parseBlocksIndex(indexBytes("a\t1.5\tc\td\tInterface/AddOns/Foo/a\n"), ["Foo"]).stage, "record-numbers");
  assert.equal(core.parseBlocksIndex(indexBytes("a\t1\tc\td\tInterface/AddOns/Foo/../a\n"), ["Foo"]).stage, "record-path");
});

test("blocks.idx parser enforces file, line, field, record and UTF-8 ceilings", () => {
  const { core } = createPageContext();
  assert.equal(core.parseBlocksIndex(new Uint8Array(3 * 1024 * 1024), ["Foo"]).stage, "file-size");
  const manyLines = Array.from({ length: 70000 }, () => "a\t1\tb\tc\td").join("\n");
  assert.equal(core.parseBlocksIndex(indexBytes(manyLines), ["Foo"]).stage, "line-count");
  const longLine = "a".repeat(5000) + "\t1\tb\tc\td";
  assert.equal(core.parseBlocksIndex(indexBytes(longLine), ["Foo"]).stage, "line-length");
  const manyRecords = Array.from({ length: 40000 }, () => "a\t1\tb\tc\td").join("\n");
  assert.equal(core.parseBlocksIndex(indexBytes(manyRecords), ["Foo"]).stage, "record-count");
  assert.equal(core.parseBlocksIndex(new Uint8Array([0x49, 0xff, 0xfe, 0x0a]), ["Foo"]).stage, "utf-8");
});

test("blocks.idx parser rejects invalid enabled folder lists and bad limits", () => {
  const { core } = createPageContext();
  assert.equal(core.parseBlocksIndex(indexBytes("a\t1\tb\tc\td\n"), ["blizzard_ui"]).stage, "folders");
  assert.equal(core.parseBlocksIndex(indexBytes("a\t1\tb\tc\td\n"), ["Foo"], { maxLines: "-5" }).stage, "limits");
  assert.equal(core.parseBlocksIndex("text", ["Foo"]).stage, "input-type");
});

test("serialized worker bootstrap can parse index rows and validate paths", () => {
  const { core } = createPageContext();
  const { scope, context } = createWorkerScopeContext();
  const source = core.buildBootstrapSource(WORKER_URL).replace(
    /\}\)\(\);\s*$/,
    "self.__maskTest = { parseBlocksIndex: parseBlocksIndex, isSafeAddonPath: isSafeAddonPath };\n})();",
  );
  vm.runInContext(source, context, { filename: "bootstrap-mask-test.js" });
  const result = vm.runInContext(
    "self.__maskTest.parseBlocksIndex(new TextEncoder().encode('f\\t12\\tk\\tm\\tInterface/AddOns/Foo/a\\n'), ['Foo'])",
    context,
  );
  assert.equal(result.ok, true);
  assert.equal(result.records.length, 2);
  assert.equal(vm.runInContext("self.__maskTest.isSafeAddonPath('Interface/AddOns/Foo/a')", context), true);
  assert.equal(scope.closed, false);
});

test("OPFS blocks.idx is read bounded and its spans are sent in the worker boot message", async () => {
  const bytes = indexBytes("file\t123\tkind\tmeta\tInterface/AddOns/Foo/a.lua\n");
  const snapshot = Array.from(bytes);
  const page = createPageContext({ opfsBytes: bytes });
  page.setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "a.lua": base64Of("x") } }] });
  vm.runInContext('new Worker("' + WORKER_URL + '", { name: "em-pthread" })', page.context);
  for (let attempt = 0; attempt < 20 && page.constructed[0].posted.length === 0; attempt += 1) {
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
  assert.equal(page.constructed[0].posted.length, 1, "worker boot message should be posted");
  const boot = page.constructed[0].posted[0].data;
  assert.equal(boot.__lhBoot, true);
  assert.equal(boot.enabledFolders.length, 1);
  assert.equal(boot.enabledFolders[0], "Foo");
  assert.equal(boot.indexSize, bytes.length);
  assert.equal(boot.maskError, null);
  const spans = Array.from(new Uint32Array(boot.maskBuffer));
  const digitStart = new TextEncoder().encode("file\t").length;
  const pathStart = new TextEncoder().encode("file\t123\tkind\tmeta\t").length;
  assert.deepEqual(spans, [digitStart, digitStart + 3, 48, 0, pathStart, pathStart + 1, 35, 0]);
  assert.deepEqual(Array.from(bytes), snapshot);
});

test("mask-record receiver validates compact span shape, bounds and enabled-folder indices", () => {
  const { core } = createPageContext();
  const valid = maskBufferFor([{ start: 2, end: 4, value: 48, folderIndex: 0 }]);
  assert.equal(core.validateMaskRecords(valid, 8, ["Foo"]).ok, true);
  for (const invalid of [
    maskBufferFor([{ start: -1, end: 4, value: 48, folderIndex: 0 }]),
    maskBufferFor([{ start: 2, end: 9, value: 48, folderIndex: 0 }]),
    maskBufferFor([{ start: 2, end: 4, value: 0, folderIndex: 0 }]),
    maskBufferFor([{ start: 2, end: 4, value: 48, folderIndex: 1 }]),
    maskBufferFor([
      { start: 2, end: 5, value: 48, folderIndex: 0 },
      { start: 4, end: 6, value: 35, folderIndex: 0 },
    ]),
    new ArrayBuffer(3),
    {},
  ]) {
    assert.equal(core.validateMaskRecords(invalid, 8, ["Foo"]).ok, false);
  }
  assert.equal(core.validateMaskRecords(valid, 1, ["Foo"]).ok, false);
  assert.equal(core.validateMaskRecords(valid, 8, ["blizzard_ui"]).ok, false);
});

test("worker rejects malformed mask records as a whole", () => {
  const { core } = createPageContext();
  const { scope, context, dispatchBoot } = bootWorkerScope(core, {
    importScriptsImpl: () => {
      scope.wasmImports = { HEAPU8: new Uint8Array(16), WebVfsStoreIo: function () {} };
      scope.assignWasmImports = function () {};
    },
  });
  dispatchBoot(undefined, {
    indexSize: 16,
    enabledFolders: ["Foo"],
    maskBuffer: maskBufferFor([
      { start: 2, end: 4, value: 48, folderIndex: 0 },
      { start: 4, end: 5, value: 35, folderIndex: 1 },
    ]),
  });
  vm.runInContext("self.assignWasmImports(); self.wasmImports.WebVfsStoreIo(1, false, 0, 16)", context);
  assert.ok(vm.runInContext("Array.from(self.wasmImports.HEAPU8).every((value) => value === 0)", context));
});

test("mask data is shared as one immutable buffer across workers when SharedArrayBuffer is available", async () => {
  const bytes = indexBytes("file\t123\tkind\tmeta\tInterface/AddOns/Foo/a.lua\n");
  const page = createPageContext({ opfsBytes: bytes, sharedBuffers: true });
  page.setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "a.lua": base64Of("x") } }] });
  for (let i = 0; i < 2; i += 1) {
    vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, page.context);
  }
  for (let attempt = 0; attempt < 100 && page.constructed.some((worker) => worker.posted.length === 0); attempt += 1) {
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
  assert.equal(page.constructed.length, 2);
  assert.ok(page.constructed.every((worker) => worker.posted.length === 1), "both workers must boot");
  const first = page.constructed[0].posted[0];
  const second = page.constructed[1].posted[0];
  assert.ok(first.data.maskBuffer instanceof SharedArrayBuffer);
  assert.equal(first.data.maskBuffer, second.data.maskBuffer,
    "both workers must observe the same immutable mask buffer");
  assert.equal(first.transfer.length, 1, "a shared buffer must never appear in the transfer list");
  assert.ok(first.transfer[0] instanceof FakePort);
  const digitStart = new TextEncoder().encode("file\t").length;
  const spans = Array.from(new Uint32Array(first.data.maskBuffer));
  assert.equal(spans.length, 8);
  assert.equal(spans[0], digitStart);
  assert.equal(first.data.maskError, null);
  const stats = page.core.maskBootstrapStats();
  assert.equal(stats.shared, true);
  assert.equal(stats.maskBytes, 32);
  assert.equal(stats.maxMaskBytes, 1024 * 1024);
  assert.equal(stats.maxTheoreticalAggregateBytes, 1024 * 1024 * 512);
  assert.equal(stats.bootsServed, 2);
  assert.equal(stats.fallbackCopies, 0);
  assert.equal(stats.aggregateMaskBytesAllocated, 32);
});

test("mask data falls back when SharedArrayBuffer construction is denied", async () => {
  const bytes = indexBytes("file\t123\tkind\tmeta\tInterface/AddOns/Foo/a.lua\n");
  const page = createPageContext({ opfsBytes: bytes, sharedBuffers: true });
  page.context.SharedArrayBuffer = class {
    constructor() {
      throw new Error("shared memory is unavailable in this page");
    }
  };
  page.setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "a.lua": base64Of("x") } }] });
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, page.context);
  for (let attempt = 0; attempt < 100 && page.constructed[0].posted.length === 0; attempt += 1) {
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
  assert.equal(page.constructed[0].posted.length, 1, "worker must boot using the fallback");
  const boot = page.constructed[0].posted[0];
  assert.ok(boot.data.maskBuffer instanceof ArrayBuffer);
  assert.equal(boot.transfer.length, 2);
  assert.ok(boot.transfer[1] instanceof ArrayBuffer);
  assert.equal(boot.data.maskError, null);
  const stats = page.core.maskBootstrapStats();
  assert.equal(stats.shared, false);
  assert.equal(stats.fallbackCopies, 1);
  assert.equal(stats.aggregateMaskBytesAllocated, 64);
});

test("mask data falls back to a per-worker copy without SharedArrayBuffer", async () => {
  const bytes = indexBytes("file\t123\tkind\tmeta\tInterface/AddOns/Foo/a.lua\n");
  const page = createPageContext({ opfsBytes: bytes });
  page.setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "a.lua": base64Of("x") } }] });
  for (let i = 0; i < 2; i += 1) {
    vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, page.context);
  }
  for (let attempt = 0; attempt < 100 && page.constructed.some((worker) => worker.posted.length === 0); attempt += 1) {
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
  assert.equal(page.constructed.length, 2);
  assert.ok(page.constructed.every((worker) => worker.posted.length === 1), "both workers must boot");
  const first = page.constructed[0].posted[0];
  const second = page.constructed[1].posted[0];
  assert.ok(first.data.maskBuffer instanceof ArrayBuffer);
  assert.notEqual(first.data.maskBuffer, second.data.maskBuffer, "each worker must own its mask copy");
  assert.equal(first.transfer.length, 2);
  assert.ok(first.transfer[0] instanceof FakePort);
  assert.ok(first.transfer[1] instanceof ArrayBuffer);
  assert.equal(first.data.maskError, null);
  const stats = page.core.maskBootstrapStats();
  assert.equal(stats.shared, false);
  assert.equal(stats.maskBytes, 32);
  assert.equal(stats.bootsServed, 2);
  assert.equal(stats.fallbackCopies, 2);
  assert.equal(stats.aggregateMaskBytesAllocated, 96);
});

test("shared masks reduce aggregate allocation across a synthetic 16-worker workload", async () => {
  const folders = ["Foo", "Bar", "Baz", "Qux", "Aux", "Toy", "Zip", "Lum"];
  const text = folders
    .map((folder) => "file\t123\tkind\tmeta\tInterface/AddOns/" + folder + "/a.lua\n")
    .join("");
  const addons = folders.map((folder) => ({ folder: folder, files: { "a.lua": base64Of("x") } }));
  const bootWorkers = async (sharedBuffers) => {
    const page = createPageContext({ opfsBytes: indexBytes(text), sharedBuffers });
    page.setPayload({ revision: "a".repeat(64), addons });
    for (let i = 0; i < 16; i += 1) {
      vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, page.context);
    }
    for (
      let attempt = 0;
      attempt < 200 && page.constructed.some((worker) => worker.posted.length === 0);
      attempt += 1
    ) {
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
    assert.ok(page.constructed.every((worker) => worker.posted.length === 1), "all 16 workers must boot");
    return page.core.maskBootstrapStats();
  };
  const sharedStats = await bootWorkers(true);
  const fallbackStats = await bootWorkers(false);
  const maskBytes = sharedStats.maskBytes;
  assert.equal(maskBytes, folders.length * 2 * 16);
  assert.equal(sharedStats.shared, true);
  assert.equal(sharedStats.fallbackCopies, 0);
  assert.equal(sharedStats.aggregateMaskBytesAllocated, maskBytes);
  assert.equal(fallbackStats.shared, false);
  assert.equal(fallbackStats.fallbackCopies, 16);
  assert.equal(fallbackStats.aggregateMaskBytesAllocated, maskBytes * 17);
  assert.ok(sharedStats.aggregateMaskBytesAllocated < fallbackStats.aggregateMaskBytesAllocated);
});

test("replacing the addon bundle rebuilds the mask and resets boot stats", async () => {
  const bytes = indexBytes("file\t123\tkind\tmeta\tInterface/AddOns/Foo/a.lua\n");
  const page = createPageContext({ opfsBytes: bytes, sharedBuffers: true });
  page.setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "a.lua": base64Of("x") } }] });
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, page.context);
  for (let attempt = 0; attempt < 100 && page.constructed[0].posted.length === 0; attempt += 1) {
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
  assert.equal(page.constructed[0].posted[0].data.enabledFolders[0], "Foo");
  assert.equal(page.core.maskBootstrapStats().bootsServed, 1);
  page.setPayload({ revision: "b".repeat(64), addons: [{ folder: "Bar", files: { "b.lua": base64Of("y") } }] });
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, page.context);
  for (let attempt = 0; attempt < 100 && page.constructed[1].posted.length === 0; attempt += 1) {
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
  const boot = page.constructed[1].posted[0];
  assert.equal(boot.data.enabledFolders[0], "Bar");
  assert.equal(boot.data.maskError, null);
  assert.equal(Array.from(new Uint32Array(boot.data.maskBuffer)).length, 0);
  const stats = page.core.maskBootstrapStats();
  assert.equal(stats.bootsServed, 1, "bundle replacement must reset boot stats");
  assert.equal(stats.maskBytes, 0);
});

test("worker masking accepts a shared mask buffer and masks guarded reads", () => {
  const { core } = createPageContext();
  const { scope, context, dispatchBoot } = bootWorkerScope(core, {
    importScriptsImpl: (url) => {
      scope.imported.push(url);
      scope.assignCalls = 0;
      scope.reads = [];
      scope.assignWasmImports = function () {
        scope.assignCalls += 1;
        scope.wasmImports = {
          WebVfsStoreIo: function (file, write, offset, count) {
            scope.reads.push({ file: file, write: write, offset: offset, count: count });
          },
          HEAPU8: scope.heap || (scope.heap = new Uint8Array(16)),
        };
      };
    },
  });
  const sharedMask = new SharedArrayBuffer(32);
  new Uint32Array(sharedMask).set([2, 4, 48, 0, 8, 9, 35, 0]);
  dispatchBoot(undefined, {
    indexSize: 16,
    enabledFolders: ["Foo"],
    maskBuffer: sharedMask,
  });
  vm.runInContext(`
    (function () {
      self.assignWasmImports();
      var imports = self.wasmImports;
      imports.WebVfsStoreIo(1, false, 0, 12);
      imports.WebVfsStoreIo(1, true, 0, 12);
      imports.WebVfsStoreIo(2, false, 0, 12);
    })()
  `, context);
  assert.equal(vm.runInContext("self.assignCalls", context), 1);
  assert.equal(vm.runInContext("self.reads.length", context), 3);
  const heap = vm.runInContext("Array.from(self.heap)", context);
  assert.equal(heap[2], 48);
  assert.equal(heap[3], 48);
  assert.equal(heap[8], 35);
  assert.equal(heap[0], 0);
  assert.equal(heap[4], 0);
});

test("worker rejects malformed shared mask records as a whole", () => {
  const { core } = createPageContext();
  const { scope, context, dispatchBoot } = bootWorkerScope(core, {
    importScriptsImpl: () => {
      scope.wasmImports = { HEAPU8: new Uint8Array(16), WebVfsStoreIo: function () {} };
      scope.assignWasmImports = function () {};
    },
  });
  const sharedMask = new SharedArrayBuffer(32);
  new Uint32Array(sharedMask).set([
    2, 4, 48, 0,
    4, 5, 35, 1,
  ]);
  dispatchBoot(undefined, {
    indexSize: 16,
    enabledFolders: ["Foo"],
    maskBuffer: sharedMask,
  });
  vm.runInContext("self.assignWasmImports(); self.wasmImports.WebVfsStoreIo(1, false, 0, 16)", context);
  assert.ok(vm.runInContext("Array.from(self.wasmImports.HEAPU8).every((value) => value === 0)", context));
});

test("canonicalUnsigned accepts canonical decimal only", () => {
  const { core } = createPageContext();
  assert.equal(core.canonicalUnsigned("0"), 0);
  assert.equal(core.canonicalUnsigned("42"), 42);
  assert.equal(core.canonicalUnsigned(""), null);
  assert.equal(core.canonicalUnsigned("007"), null);
  assert.equal(core.canonicalUnsigned("+1"), null);
  assert.equal(core.canonicalUnsigned("1.5"), null);
  assert.equal(core.canonicalUnsigned("1e3"), null);
  assert.equal(core.canonicalUnsigned("0x10"), null);
  assert.equal(core.canonicalUnsigned("-1"), null);
  assert.equal(core.canonicalUnsigned("999999999999999999"), null);
});

test("isSafeAddonPath enforces the addon prefix and folder contract", () => {
  const { core } = createPageContext();
  assert.equal(core.isSafeAddonPath("Interface/AddOns/Foo/main.lua"), true);
  assert.equal(core.isSafeAddonPath("Interface/AddOns/Foo/sub/dir.lua"), true);
  assert.equal(core.isSafeAddonPath("Interface/AddOns/blizzard_ui/main.lua"), false);
  assert.equal(core.isSafeAddonPath("Interface/AddOns/Foo/../main.lua"), false);
  assert.equal(core.isSafeAddonPath("scripts/main.lua"), false);
  assert.equal(core.isSafeAddonPath("Interface/AddOns/Foo"), false);
  assert.equal(core.isSafeAddonPath("Interface/AddOns/"), false);
});

test("resolveBundleEntry finds exact folder and file matches only", () => {
  const { core } = createPageContext();
  const payload = { revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "main.lua": "QQ==" } }] };
  assert.ok(core.resolveBundleEntry(payload, "Interface/AddOns/Foo/main.lua"));
  assert.equal(core.resolveBundleEntry(payload, "Interface/AddOns/Foo/other.lua"), null);
  assert.equal(core.resolveBundleEntry(payload, "Interface/AddOns/Bar/main.lua"), null);
  assert.equal(core.resolveBundleEntry(payload, "Interface/AddOns/Foo"), null);
  assert.equal(core.resolveBundleEntry(null, "Interface/AddOns/Foo/main.lua"), null);
});

test("bootstrap source embeds the exact original url without remote fetches", () => {
  const { core } = createPageContext();
  const source = core.buildBootstrapSource(WORKER_URL);
  assert.ok(!source.includes("eval("));
  assert.ok(!source.includes("fetch("));
  assert.ok(!source.includes("document."));
  assert.ok(!source.includes("window."));
  assert.ok(source.includes(JSON.stringify(WORKER_URL)));
  assert.ok(source.includes('"use strict"'));
  assert.ok(source.includes("lhMaskRecords"));
});

test("buildBootstrapSource rejects non-https urls", () => {
  const { core } = createPageContext();
  assert.throws(() => core.buildBootstrapSource("http://lasthavens.com/game/w.js"), /lh-worker-bootstrap-url/);
  assert.throws(() => core.buildBootstrapSource("https://evil.example.com/w.js"), /lh-worker-bootstrap-url/);
});


test("pthread worker fetch honors AbortSignal and releases its bridge request", async () => {
  const { core } = createPageContext();
  const { context, scope, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const controller = new AbortController();
  const reason = new Error("cancelled by caller");
  const request = new Request(
    "https://lasthavens.com/game/Interface/AddOns/Foo/main.lua",
    { signal: controller.signal },
  );
  const pending = context.self.fetch(request);
  await Promise.resolve();
  await Promise.resolve();
  const timer = scope.timers.find((entry) => entry.ms === 20000 && !entry.cleared);
  assert.ok(timer, "the worker bridge request should have a timeout");
  controller.abort(reason);
  await assert.rejects(pending, (error) => error === reason);
  assert.equal(timer.cleared, true, "aborting should release the in-flight timer");
});

test("pthread fetch keeps game-manifest appending after addon fetch installation", async () => {
  const { core } = createPageContext();
  const { context, dispatchBoot } = bootWorkerScope(core);
  dispatchBoot(undefined, {
    enabledFolders: ["Foo"],
    manifestEntries: [{ path: "Interface/AddOns/Foo/main.lua", sizeBytes: 12 }],
  });
  const response = await context.self.fetch("https://lasthavens.com/game-manifest.txt");
  assert.equal(response.status, 200);
  assert.match(await response.text(), /12\tInterface\/AddOns\/Foo\/main\.lua/);
});

test("pthread worker fetch forwards addon requests through the bounded bridge", async () => {
  const { core } = createPageContext();
  const { context, workerPort, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const pending = context.self.fetch(
    new Request("https://lasthavens.com/game/Interface/AddOns/Foo/main.lua"),
    { headers: { range: "bytes=2-5" } },
  );
  await Promise.resolve();
  await Promise.resolve();
  grantAdmission(workerPort);
  const request = workerPort.posted.find((entry) => entry && entry.type === "lhAddonRequest");
  assert.ok(request, "addon fetch must use the existing worker bridge");
  assert.equal(request.method, "GET");
  assert.equal(request.path, "game/Interface/AddOns/Foo/main.lua");
  assert.ok(request.headers.some(([name, value]) => name === "range" && value === "bytes=2-5"));
  workerPort.dispatch({
    type: "lhAddonResponse",
    requestId: request.requestId,
    status: 206,
    statusText: "Partial Content",
    headers: ["content-type: text/plain", "content-range: bytes 2-5/10"].join("\r\n"),
    byteLength: 4,
    bytes: bytesBuffer("2345"),
  });
  const response = await pending;
  assert.equal(response.status, 206);
  assert.equal(response.headers.get("content-range"), "bytes 2-5/10");
  assert.equal(await response.text(), "2345");
});

test("pthread worker fetch supports HEAD with headers and an empty body", async () => {
  const { core } = createPageContext();
  const { context, workerPort, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const pending = context.self.fetch(
    "https://lasthavens.com/game/Interface/AddOns/Foo/main.lua",
    { method: "HEAD" },
  );
  await Promise.resolve();
  await Promise.resolve();
  grantAdmission(workerPort);
  const request = workerPort.posted.find((entry) => entry && entry.type === "lhAddonRequest");
  assert.ok(request, "HEAD fetch must use the existing worker bridge");
  assert.equal(request.method, "HEAD");
  workerPort.dispatch({
    type: "lhAddonResponse",
    requestId: request.requestId,
    status: 200,
    statusText: "OK",
    headers: ["content-type: text/plain", "content-length: 11"].join("\r\n"),
    byteLength: 0,
    bytes: null,
  });
  const response = await pending;
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("content-length"), "11");
  assert.equal(await response.text(), "");
});

test("pthread worker fetch keeps unrelated URLs on native fetch", async () => {
  const { core } = createPageContext();
  const { context, dispatchBoot } = bootWorkerScope(core);
  dispatchBoot();
  const response = await context.self.fetch("https://lasthavens.com/game/ordinary.txt");
  assert.equal(await response.text(), "native");
});


test("worker file bridge serves single, multiple and unsatisfiable fetch ranges", () => {
  const page = createPageContext();
  const core = page.core;
  const xhrCore = page.context.__LHAddonXhrOverlayCore;
  const payload = {
    revision: "a".repeat(64),
    addons: [{ folder: "Foo", files: { "main.lua": Buffer.from("0123456789").toString("base64") } }],
  };
  const request = (range) => ({
    method: "GET",
    path: "game/Interface/AddOns/Foo/main.lua",
    origin: "https://lasthavens.com",
    headers: [["range", range]],
  });
  const single = core.serveWorkerFileRequest(payload, request("bytes=2-5"), xhrCore);
  assert.equal(single.status, 206);
  assert.equal(Buffer.from(single.bytes).toString(), "2345");
  assert.match(single.headers, /content-range: bytes 2-5\/10/i);

  const multiple = core.serveWorkerFileRequest(payload, request("bytes=0-1,8-9"), xhrCore);
  assert.equal(multiple.status, 206);
  assert.match(multiple.headers, /multipart\/byteranges/i);
  const multipart = Buffer.from(multiple.bytes).toString("latin1");
  assert.match(multipart, /01/);
  assert.match(multipart, /89/);

  const unsatisfiable = core.serveWorkerFileRequest(payload, request("bytes=20-30"), xhrCore);
  assert.equal(unsatisfiable.status, 416);
  assert.match(unsatisfiable.headers, /bytes \*\/10/i);

  const encodedSeparator = core.serveWorkerFileRequest(payload, {
    method: "GET",
    path: "game/Interface%2FAddOns%2FFoo/main.lua",
    origin: "https://lasthavens.com",
    headers: [],
  }, xhrCore);
  assert.equal(encodedSeparator.status, 404, "encoded path separators must fail closed");
  const malformedSuffix = core.serveWorkerFileRequest(payload, {
    method: "GET",
    path: "game/Interface%2FAddOns%2FFoo%ZZ/main.lua",
    origin: "https://lasthavens.com",
    headers: [],
  }, xhrCore);
  assert.equal(malformedSuffix.status, 404, "malformed encoded addon candidates must fail closed");
  const mixedEncodedSuffix = core.serveWorkerFileRequest(payload, {
    method: "GET",
    path: "game/Interface/AddOns%2FFoo%ZZ/main.lua",
    origin: "https://lasthavens.com",
    headers: [],
  }, xhrCore);
  assert.equal(mixedEncodedSuffix.status, 404, "mixed encoded separators must fail closed");

  const builtinPassThrough = core.serveWorkerFileRequest(payload, {
    method: "GET",
    path: "blocks/Interface/AddOns/Other/bundle-1.bin",
    origin: "https://lasthavens.com",
    headers: [],
  }, xhrCore);
  assert.equal(builtinPassThrough.status, 0);
  assert.equal(builtinPassThrough.statusText, "LH Native Passthrough");
});


test("pthread worker fetch has a bounded bridge timeout", async () => {
  const { core } = createPageContext();
  const { context, scope, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const pending = context.self.fetch(
    "https://lasthavens.com/game/Interface/AddOns/Foo/main.lua",
  );
  const timer = scope.timers.find((entry) => entry.ms === 20000 && !entry.cleared);
  assert.ok(timer, "worker addon request must have a 20-second timeout");
  timer.fn();
  await assert.rejects(pending, /Fetch timed out/);
});


test("pthread worker fetch resolves relative addon URLs against the original worker URL", async () => {
  const { core } = createPageContext();
  const { context, workerPort, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const pending = context.self.fetch("/game/Interface/AddOns/Foo/main.lua");
  grantAdmission(workerPort);
  const request = workerPort.posted.find((entry) => entry && entry.type === "lhAddonRequest");
  assert.ok(request, "relative addon URL must use the bridge");
  assert.equal(request.path, "game/Interface/AddOns/Foo/main.lua");
  workerPort.dispatch({
    type: "lhAddonResponse",
    requestId: request.requestId,
    status: 200,
    statusText: "OK",
    headers: "content-type: text/plain",
    byteLength: 8,
    bytes: bytesBuffer("relative"),
  });
  const response = await pending;
  assert.equal(await response.text(), "relative");
});

test("worker boots with the current manifest and serves WebVFS blocks only for that revision", async () => {
  const page = createPageContext();
  const bundle = (revision, folder) => ({
    revision: revision.repeat(64),
    addons: [{ folder, files: { "main.lua": base64Of("a".repeat(4096) + folder) } }],
  });
  const startWorker = () => new page.context.Worker(WORKER_URL, { name: "em-pthread" });
  const requestBlock = (port, folder) => {
    port.dispatch({
      type: "lhAddonAdmissionRequest",
      requestId: "block",
    });
    const grant = port.posted.at(-1);
    assert.equal(grant.type, "lhAddonAdmission");
    assert.equal(grant.granted, true);
    port.dispatch({
      type: "lhAddonRequest",
      requestId: "block",
      method: "GET",
      path: "/blocks/Interface/AddOns/" + folder + "/main.lua/140000-1-4k.bin",
    });
    return port.posted.at(-1);
  };

  page.setPayload(null);
  page.context.__bridge.getState = () => ({ ready: false });
  const first = startWorker();
  assert.equal(first.posted.length, 0);
  page.setPayload(bundle("a", "Foo"));
  page.state.timers.find((timer) => timer.ms === 50).fn();
  await new Promise(setImmediate);
  assert.deepEqual(Array.from(first.posted[0].data.enabledFolders), ["Foo"]);
  const firstPort = page.channels[0].port1;
  const block = requestBlock(firstPort, "Foo");
  assert.equal(block.status, 206);
  assert.equal(Buffer.from(block.bytes).toString(), "Foo");

  page.setPayload(bundle("b", "Bar"));
  assert.equal(requestBlock(firstPort, "Foo").status, 404);
  assert.equal(requestBlock(firstPort, "Bar").bytes, null);
  const second = startWorker();
  await new Promise(setImmediate);
  assert.deepEqual(Array.from(second.posted[0].data.enabledFolders), ["Bar"]);
  assert.equal(requestBlock(page.channels[1].port1, "Foo").status, 404);
  assert.equal(requestBlock(page.channels[1].port1, "Bar").status, 206);
});

test("a revision replaced while the worker reads its manifest never reaches the boot port", async () => {
  const page = createPageContext();
  let finishFetch;
  page.context.fetch = () => new Promise((resolve) => { finishFetch = resolve; });
  page.setPayload({ revision: "a".repeat(64), addons: [{ folder: "Old", files: { "old.toc": "QQ==" } }] });
  const worker = new page.context.Worker(WORKER_URL, { name: "em-pthread" });
  page.setPayload({ revision: "b".repeat(64), addons: [] });
  finishFetch({ ok: true, text: async () => "" });
  await new Promise(setImmediate);
  assert.equal(worker.posted.length, 0);
  page.state.timers.find((timer) => timer.ms === 0).fn();
  finishFetch({ ok: true, text: async () => "" });
  await new Promise(setImmediate);
  assert.equal(worker.posted.length, 1);
  assert.deepEqual(Array.from(worker.posted[0].data.manifestEntries), []);
});

test("a rejected worker manifest cannot serve even its individually valid file", async () => {
  const page = createPageContext();
  page.setPayload({
    revision: "a".repeat(64),
    addons: [{ folder: "Foo", files: { "main.lua": "QQ==", "../bad": "Qg==" } }],
  });
  const worker = new page.context.Worker(WORKER_URL, { name: "em-pthread" });
  await new Promise(setImmediate);
  assert.equal(worker.posted[0].data.maskError, "manifest-path");
  const port = page.channels[0].port1;
  port.dispatch({
    type: "lhAddonRequest", requestId: "file", method: "GET",
    path: "/game/Interface/AddOns/Foo/main.lua",
  });
  assert.equal(port.posted.at(-1).status, 404);
  assert.equal(port.posted.at(-1).bytes, null);
});

test("aggregate admission budget grants, queues and denies worker requests across workers", () => {
  const page = createPageContext();
  const workers = [];
  for (let i = 0; i < 8; i += 1) {
    workers.push(new page.context.Worker(WORKER_URL, { name: "em-pthread" }));
  }
  const core = page.core;
  const limits = core.workerRequestPressure();
  assert.equal(limits.maxInflight, 16);
  assert.equal(limits.maxPending, 32);

  const dispatchAdmission = (workerIndex, requestId) => {
    page.channels[workerIndex].port1.dispatch({ type: "lhAddonAdmissionRequest", requestId });
  };
  const grantedDecisions = (workerIndex) =>
    page.channels[workerIndex].port1.posted.filter(
      (data) => data && data.type === "lhAddonAdmission" && data.granted === true,
    );
  const deniedDecisions = (workerIndex) =>
    page.channels[workerIndex].port1.posted.filter(
      (data) => data && data.type === "lhAddonAdmission" && data.granted === false,
    );

  for (let i = 0; i < 48; i += 1) {
    dispatchAdmission(i % 8, "r" + i);
  }
  let pressure = core.workerRequestPressure();
  assert.equal(pressure.granted, 16);
  assert.equal(pressure.peakGranted, 16);
  assert.equal(pressure.queued, 32);
  assert.equal(pressure.peakQueued, 32);
  for (let i = 0; i < 8; i += 1) {
    assert.equal(grantedDecisions(i).length, 2);
    assert.equal(deniedDecisions(i).length, 0);
  }

  for (let i = 0; i < 8; i += 1) {
    dispatchAdmission(i, "x" + i);
  }
  pressure = core.workerRequestPressure();
  assert.equal(pressure.granted, 16);
  assert.equal(pressure.queued, 32);
  for (let i = 0; i < 8; i += 1) {
    assert.equal(deniedDecisions(i).length, 1, "worker " + i + " denied when queue and budget full");
  }
});

test("released admission slots pump the pending queue round-robin so no worker starves", () => {
  const page = createPageContext();
  const workers = [];
  for (let i = 0; i < 3; i += 1) {
    workers.push(new page.context.Worker(WORKER_URL, { name: "em-pthread" }));
  }
  const core = page.core;
  for (let i = 0; i < 16; i += 1) {
    page.channels[0].port1.dispatch({ type: "lhAddonAdmissionRequest", requestId: "g" + i });
  }
  for (let i = 0; i < 4; i += 1) {
    page.channels[1].port1.dispatch({ type: "lhAddonAdmissionRequest", requestId: "w1-" + i });
  }
  for (let i = 0; i < 4; i += 1) {
    page.channels[2].port1.dispatch({ type: "lhAddonAdmissionRequest", requestId: "w2-" + i });
  }
  let pressure = core.workerRequestPressure();
  assert.equal(pressure.granted, 16);
  assert.equal(pressure.queued, 8);

  for (let i = 0; i < 16; i += 1) {
    page.channels[0].port1.dispatch({ type: "lhAddonRequestComplete", requestId: "g" + i });
  }
  pressure = core.workerRequestPressure();
  assert.equal(pressure.granted, 8);
  assert.equal(pressure.queued, 0);

  const grantsFor = (workerIndex) =>
    page.channels[workerIndex].port1.posted
      .filter((data) => data && data.type === "lhAddonAdmission" && data.granted === true)
      .map((data) => data.requestId);
  const firstWorkerGrants = grantsFor(1);
  const secondWorkerGrants = grantsFor(2);
  assert.deepEqual(firstWorkerGrants, ["w1-0", "w1-1", "w1-2", "w1-3"]);
  assert.deepEqual(secondWorkerGrants, ["w2-0", "w2-1", "w2-2", "w2-3"]);
  assert.ok(
    firstWorkerGrants.indexOf("w1-1") > secondWorkerGrants.indexOf("w2-0"),
    "round-robin must interleave workers instead of draining one first",
  );
});

test("request completion and worker teardown release granted and queued slots", () => {
  const page = createPageContext();
  const workers = [];
  for (let i = 0; i < 3; i += 1) {
    workers.push(new page.context.Worker(WORKER_URL, { name: "em-pthread" }));
  }
  const core = page.core;
  for (let i = 0; i < 16; i += 1) {
    page.channels[0].port1.dispatch({ type: "lhAddonAdmissionRequest", requestId: "g" + i });
  }
  for (let i = 0; i < 4; i += 1) {
    page.channels[1].port1.dispatch({ type: "lhAddonAdmissionRequest", requestId: "w1-" + i });
  }
  for (let i = 0; i < 4; i += 1) {
    page.channels[2].port1.dispatch({ type: "lhAddonAdmissionRequest", requestId: "w2-" + i });
  }
  let pressure = core.workerRequestPressure();
  assert.equal(pressure.granted, 16);
  assert.equal(pressure.queued, 8);

  page.channels[1].port1.dispatch({ type: "lhAddonRequestComplete", requestId: "w1-1" });
  pressure = core.workerRequestPressure();
  assert.equal(pressure.queued, 7, "completion removes a queued request");

  workers[0].terminate();
  pressure = core.workerRequestPressure();
  assert.equal(pressure.granted, 7, "teardown releases the worker's granted slots and pumps others in");
  assert.equal(pressure.queued, 0, "teardown drops the worker's own queued requests and pumps the rest");
  const grantsForThird = page.channels[2].port1.posted.filter(
    (data) => data && data.type === "lhAddonAdmission" && data.granted === true,
  );
  assert.equal(grantsForThird.length, 4, "freed capacity is pumped to other workers");
});

test("unsolicited file requests without a granted admission fail closed with 404", () => {
  const page = createPageContext();
  page.setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "main.lua": base64Of("hello") } }] });
  new page.context.Worker(WORKER_URL, { name: "em-pthread" });
  const port = page.channels[0].port1;
  port.dispatch({
    type: "lhAddonRequest",
    requestId: "ungranted",
    method: "GET",
    path: "/game/Interface/AddOns/Foo/main.lua",
  });
  const response = port.posted.at(-1);
  assert.equal(response.type, "lhAddonResponse");
  assert.equal(response.requestId, "ungranted");
  assert.equal(response.status, 404);
  assert.equal(page.core.workerRequestPressure().granted, 0);
});

test("granted responses transfer the exact body buffer and never carry base64", async () => {
  const page = createPageContext();
  page.setPayload({ revision: "a".repeat(64), addons: [{ folder: "Foo", files: { "main.lua": base64Of("hello") } }] });
  new page.context.Worker(WORKER_URL, { name: "em-pthread" });
  for (let attempt = 0; attempt < 100 && page.constructed[0].posted.length === 0; attempt += 1) {
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
  const port = page.channels[0].port1;
  port.dispatch({ type: "lhAddonAdmissionRequest", requestId: "t1" });
  const grant = port.posted.at(-1);
  assert.equal(grant.type, "lhAddonAdmission");
  assert.equal(grant.granted, true);
  port.dispatch({
    type: "lhAddonRequest",
    requestId: "t1",
    method: "GET",
    path: "/game/Interface/AddOns/Foo/main.lua",
  });
  const response = port.posted.at(-1);
  assert.equal(response.type, "lhAddonResponse");
  assert.equal(response.status, 200);
  assert.equal(response.base64, undefined, "binary responses must not carry a base64 field");
  assert.ok(response.bytes instanceof ArrayBuffer);
  assert.equal(Buffer.from(response.bytes).toString(), "hello");
  assert.equal(response.byteLength, 5);
  const transfer = port.transfers.at(-1);
  assert.equal(transfer.length, 1);
  assert.equal(transfer[0], response.bytes, "the body buffer must be transferred, not copied");
  assert.equal(page.core.workerRequestPressure().granted, 0, "slot released after the response");
  port.dispatch({ type: "lhAddonRequestComplete", requestId: "t1" });
  assert.equal(page.core.workerRequestPressure().granted, 0);
});

test("denied admission completes the worker XHR with 503 and never posts the file request", () => {
  const { core } = createPageContext();
  const { context, workerPort, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const xhr = vm.runInContext(`
    (function () {
      var request = new self.XMLHttpRequest();
      request.open("GET", "https://lasthavens.com/game/Interface/AddOns/Foo/main.lua", true);
      var events = [];
      request.onload = function () { events.push("load"); };
      request.onloadend = function () { events.push("loadend"); };
      request.send();
      return { request: request, events: events };
    })()
  `, context);
  const admissionRequest = workerPort.posted.find((data) => data && data.type === "lhAddonAdmissionRequest");
  assert.ok(admissionRequest, "send must ask the page for admission");
  workerPort.dispatch({ type: "lhAddonAdmission", requestId: admissionRequest.requestId, granted: false });
  assert.equal(xhr.request.status, 503);
  assert.equal(xhr.request.statusText, "Service Unavailable");
  assert.equal(xhr.request.readyState, 4);
  assert.equal(xhr.events.join(","), "load,loadend");
  assert.equal(
    workerPort.posted.filter((data) => data && data.type === "lhAddonRequest").length,
    0,
    "denied requests must never reach the file-serving path",
  );
});

test("worker XHR timeout while awaiting admission releases the slot with a completion signal", () => {
  const { core } = createPageContext();
  const { context, scope, workerPort, dispatchBoot } = bootWorkerScope(core, {
    nativeXHR: class NativeWorkerXHR {
      open() {}
      send() {}
    },
  });
  dispatchBoot();
  const xhr = vm.runInContext(`
    (function () {
      var request = new self.XMLHttpRequest();
      request.open("GET", "https://lasthavens.com/game/Interface/AddOns/Foo/main.lua", true);
      var events = [];
      request.ontimeout = function () { events.push("timeout"); };
      request.onloadend = function () { events.push("loadend"); };
      request.send();
      return { request: request, events: events };
    })()
  `, context);
  const timer = scope.timers.find((entry) => entry.ms === 20000 && !entry.cleared);
  assert.ok(timer, "the request should be bounded by the request timeout");
  timer.fn();
  const completion = workerPort.posted.find((data) => data && data.type === "lhAddonRequestComplete");
  assert.ok(completion, "timeout must signal the page so the slot can be released");
  assert.equal(xhr.request.status, 0);
  assert.equal(xhr.events.join(","), "timeout,loadend");
  assert.equal(
    workerPort.posted.filter((data) => data && data.type === "lhAddonRequest").length,
    0,
  );
});

test("grant postMessage failure tears the worker down and releases its aggregate slots", () => {
  const page = createPageContext();
  const worker = new page.context.Worker(WORKER_URL, { name: "em-pthread" });
  const port = page.channels[0].port1;
  port.dispatch({ type: "lhAddonAdmissionRequest", requestId: "ok" });
  assert.equal(page.core.workerRequestPressure().granted, 1);
  port.postMessage = function () {
    throw new Error("port closed");
  };
  port.dispatch({ type: "lhAddonAdmissionRequest", requestId: "boom" });
  assert.equal(page.core.workerRequestPressure().granted, 0, "teardown releases granted slots");
  assert.equal(worker.terminated, true, "a failed grant post tears the worker down");
  port.postMessage = function (data) {
    this.posted.push(data);
  };
  port.dispatch({ type: "lhAddonAdmissionRequest", requestId: "after-teardown" });
  assert.equal(page.core.workerRequestPressure().granted, 0, "torn-down workers are never re-admitted");
});

test("worker diagnostics tracks registration, ready and termination transitions", () => {
  const { context, constructed, channels, core } = createPageContext();
  vm.runInContext(
    `globalThis.__w1 = new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`,
    context,
  );
  const worker = constructed[0];
  let snap = JSON.parse(JSON.stringify(core.workerDiagnosticsSnapshot()));
  assert.equal(snap.liveWorkers, 1);
  assert.equal(snap.maxWorkers, 512);
  assert.equal(snap.totals.booted, 0);
  assert.equal(snap.totals.failed, 0);
  assert.equal(snap.totals.terminated, 0);
  assert.equal(snap.workers.length, 1);
  assert.equal(snap.workers[0].state, "booting");
  assert.equal(snap.workers[0].name, "em-pthread");
  assert.ok(Number.isInteger(snap.workers[0].id));
  assert.ok(snap.workers[0].createdAt > 0);
  assert.ok(snap.capturedAt > 0);
  channels[0].port1.dispatch({ __lhReady: true });
  snap = JSON.parse(JSON.stringify(core.workerDiagnosticsSnapshot()));
  assert.equal(snap.totals.booted, 1);
  assert.equal(snap.workers[0].state, "ready");
  vm.runInContext("__w1.terminate();", context);
  snap = JSON.parse(JSON.stringify(core.workerDiagnosticsSnapshot()));
  assert.equal(snap.liveWorkers, 0);
  assert.equal(snap.totals.terminated, 1);
  assert.equal(snap.totals.booted, 1);
  assert.equal(worker.terminated, true);
});

test("worker diagnostics keeps the live list consistent with the registry", () => {
  const { context, core } = createPageContext();
  vm.runInContext(
    `
    globalThis.__ws = [];
    for (let i = 0; i < 5; i += 1) {
      __ws.push(new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" }));
    }
  `,
    context,
  );
  let snap = JSON.parse(JSON.stringify(core.workerDiagnosticsSnapshot()));
  assert.equal(snap.liveWorkers, 5);
  assert.equal(snap.workers.length, 5);
  vm.runInContext("__ws[1].terminate(); __ws[3].terminate();", context);
  snap = JSON.parse(JSON.stringify(core.workerDiagnosticsSnapshot()));
  assert.equal(snap.liveWorkers, 3);
  assert.equal(snap.totals.terminated, 2);
});

test("worker diagnostics counts failed signals and boot timeouts as failures", () => {
  const { context, constructed, channels, state, core } = createPageContext();
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  channels[0].port1.dispatch({ type: "lhWorkerFailed", stage: "queue-overflow" });
  let snap = JSON.parse(JSON.stringify(core.workerDiagnosticsSnapshot()));
  assert.equal(snap.liveWorkers, 0);
  assert.equal(snap.totals.failed, 1);
  assert.equal(snap.totals.terminated, 0);
  assert.equal(constructed[0].terminated, true);
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  state.timers.find((timer) => timer.ms === 20000 && !timer.cleared).fn();
  snap = JSON.parse(JSON.stringify(core.workerDiagnosticsSnapshot()));
  assert.equal(snap.liveWorkers, 0);
  assert.equal(snap.totals.failed, 2);
  assert.equal(snap.totals.terminated, 0);
});

test("worker diagnostics counts constructor failures without consuming a slot", () => {
  const page = createPageContext();
  FakeNativeWorker.failConstruction = true;
  assert.throws(() => {
    vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, page.context);
  }, /native construction failed/);
  const snap = JSON.parse(JSON.stringify(page.core.workerDiagnosticsSnapshot()));
  assert.equal(snap.liveWorkers, 0);
  assert.equal(snap.totals.failed, 1);
});

test("worker diagnostics assigns stable session-local ids and sanitizes names", () => {
  const { context, core } = createPageContext();
  vm.runInContext(
    `
    new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread evil/with:query?x=1" });
    new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread-2" });
    new Worker(${JSON.stringify(WORKER_URL)}, { name: "***PTHREAD***" });
  `,
    context,
  );
  const snap = JSON.parse(JSON.stringify(core.workerDiagnosticsSnapshot()));
  assert.equal(snap.workers.length, 3);
  assert.equal(snap.workers[0].name, "em-pthreadevilwithqueryx1");
  assert.equal(snap.workers[1].name, "em-pthread-2");
  assert.equal(snap.workers[2].name, "PTHREAD");
  assert.ok(snap.workers[1].id > snap.workers[0].id);
  assert.ok(snap.workers[2].id > snap.workers[1].id);
});

test("worker diagnostics snapshot is a bounded allowlist with no urls", () => {
  const { context, core } = createPageContext();
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  const rawSnapshot = core.workerDiagnosticsSnapshot();
  assert.ok(Object.isFrozen(rawSnapshot));
  assert.ok(Object.isFrozen(rawSnapshot.totals));
  assert.ok(Object.isFrozen(rawSnapshot.requestPressure));
  assert.ok(Object.isFrozen(rawSnapshot.mask));
  assert.ok(Object.isFrozen(rawSnapshot.workers));
  assert.ok(Object.isFrozen(rawSnapshot.workers[0]));
  const snap = JSON.parse(JSON.stringify(rawSnapshot));
  assert.equal(snap.pthreadPool, null, "pthread occupancy is never claimed");
  assert.equal(snap.hardwareConcurrency, 4);
  const flat = JSON.stringify(snap);
  assert.ok(!flat.includes("http"));
  assert.ok(!flat.includes("://"));
  assert.ok(!flat.includes("emscripten.py"));
  assert.ok(!flat.includes("blob:"));
  assert.deepEqual(Object.keys(snap).sort(), [
    "capturedAt",
    "hardwareConcurrency",
    "liveWorkers",
    "mask",
    "maxWorkers",
    "pthreadPool",
    "requestPressure",
    "totals",
    "workers",
  ]);
  assert.deepEqual(Object.keys(snap.workers[0]).sort(), [
    "createdAt",
    "id",
    "lastChange",
    "name",
    "state",
  ]);
});

test("worker diagnostics embeds live request pressure and mask stats", () => {
  const { context, core, channels } = createPageContext();
  vm.runInContext(`new Worker(${JSON.stringify(WORKER_URL)}, { name: "em-pthread" });`, context);
  channels[0].port1.dispatch({ type: "lhAddonAdmissionRequest", requestId: "r1" });
  const snap = JSON.parse(JSON.stringify(core.workerDiagnosticsSnapshot()));
  assert.deepEqual(snap.requestPressure, {
    granted: 1,
    peakGranted: 1,
    queued: 0,
    peakQueued: 0,
    maxInflight: 16,
    maxPending: 32,
  });
  assert.equal(snap.mask.shared, false);
  assert.ok(snap.mask.maxMaskBytes > 0);
});
