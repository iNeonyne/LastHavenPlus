"use strict";

/**
 * Isolated-world relay for the ZIP 0.5.1 addon payload.
 *
 * The content script requests one bounded native chunk at a time through the extension background,
 * validates the complete payload, then exposes read-only getters into the exact game page realm.
 * No page-forgeable window message is accepted and page code cannot mutate the isolated source.
 */
(function installIsolatedAddonBridge() {
  const GAME_ORIGINS = new Set(["https://lasthavens.com", "https://alt.lasthavens.com"]);
  const BRIDGE_KEY = "__LASTHAVEN_ADDON_BRIDGE__";
  const core = globalThis.__LHAddonRuntimeCore;
  const MAX_STARTUP_WAIT_MS = 20000;
  const MAX_RUNTIME_BUNDLE_BYTES = 16 * 1024 * 1024;
  const MAX_RUNTIME_FILE_BYTES = 8 * 1024 * 1024;
  const MAX_RUNTIME_FILES = 1024;
  const MAX_RUNTIME_ADDONS = 128;
  const MAX_RUNTIME_PATH_CHARS = 512;
  const MAX_MANIFEST_PAGE_ITEMS = 32;
  const MAX_FILE_CHUNK_BYTES = 32 * 1024;

  if (!core || typeof core.validatePayload !== "function") {
    return;
  }
  let pageUrl;
  try {
    pageUrl = new URL(location.href);
  } catch (_error) {
    return;
  }
  if (
    !GAME_ORIGINS.has(pageUrl.origin) ||
      pageUrl.username !== "" ||
      pageUrl.password !== "" ||
      pageUrl.port !== "" ||
      (pageUrl.pathname !== "/play" && pageUrl.pathname !== "/play/")
  ) {
    return;
  }

  // Only fixed labels cross the extension boundary. Never stringify a rejection reason.
  const seenDiagnostics = new Set();
  function reportDiagnostic(detail) {
    if (seenDiagnostics.size >= 16 || seenDiagnostics.has(detail)) return;
    seenDiagnostics.add(detail);
    try {
      browser.runtime.sendMessage({ type: "startupDiagnostic", detail }).catch(() => {});
    } catch (_error) {
      // Diagnostics must never interrupt the game or addon bootstrap.
    }
  }

  function coordinate(value) {
    return Number.isInteger(value) && value > 0 && value <= 999999 ? value : 0;
  }

  const PAGE_ERROR_KIND = /^(?:error|typeerror|referenceerror|syntaxerror|rangeerror|errorevent)$/;
  const FRAME_SCRIPTS = ["main.js", "game.js", "index.js"];
  const MAX_PAGE_ERROR_FRAMES = 4;
  const MAX_COORDINATE = 999999;
  const MAX_STACK_CHARS = 2048;

  // Gecko stack lines are `functionName@file:line:column`. Function names are discarded; only a
  // validated script basename (or `unknown`) plus bounded coordinates survive.
  function pageErrorFrame(rawFrame) {
    const at = rawFrame.lastIndexOf("@");
    if (at === -1) return null;
    const location = rawFrame.slice(at + 1);
    const columnStart = location.lastIndexOf(":") + 1;
    if (columnStart === 0) return null;
    const lineStart = location.lastIndexOf(":", columnStart - 2) + 1;
    const line = Number(location.slice(lineStart, columnStart - 1));
    const column = Number(location.slice(columnStart));
    if (!Number.isInteger(line) || !Number.isInteger(column)) return null;
    if (line <= 0 || line > MAX_COORDINATE || column <= 0 || column > MAX_COORDINATE) return null;
    const path = location.slice(0, lineStart - 1);
    const slash = path.lastIndexOf("/");
    const base = (slash === -1 ? path : path.slice(slash + 1)).split(/[?#]/, 1)[0];
    return { file: FRAME_SCRIPTS.includes(base) ? base : "unknown", line: line, column: column };
  }

  function parsePageErrorStack(stack) {
    const frames = [];
    if (typeof stack !== "string") return frames;
    for (const rawFrame of stack.slice(0, MAX_STACK_CHARS).split("\n")) {
      if (frames.length >= MAX_PAGE_ERROR_FRAMES) break;
      const frame = pageErrorFrame(rawFrame);
      if (frame) frames.push(frame);
    }
    return frames;
  }

  function reportPageError(kind, frames) {
    const detail =
      kind + "|" + frames.map((frame) => `${frame.file}:${frame.line}:${frame.column}`).join("|");
    if (seenDiagnostics.size >= 16 || seenDiagnostics.has(detail)) return;
    seenDiagnostics.add(detail);
    try {
      browser.runtime.sendMessage({ type: "pageError", kind: kind, frames: frames }).catch(() => {});
    } catch (_error) {
      // Diagnostics must never interrupt the game or addon bootstrap.
    }
  }

  window.addEventListener?.("error", (event) => {
    if (!event.isTrusted || typeof event.message !== "string") return;
    const prefix = event.message.slice(0, 80);
    const kind = /^uncaught exception: \[object ErrorEvent\]/i.test(prefix) ? "errorevent" : /^(?:uncaught(?: exception)?:? )?(TypeError|ReferenceError|SyntaxError|RangeError|ErrorEvent)(?:[: ]|$)/i
      .exec(prefix)?.[1]?.toLowerCase() || "error";
    if (!PAGE_ERROR_KIND.test(kind)) return;
    let source = "unknown";
    try {
      const name = new URL(event.filename).pathname.split("/").pop();
      if (["main.js", "game.js", "index.js"].includes(name)) source = name;
    } catch (_error) {
      // Opaque and inline script sources have no safe filename.
    }
    let stack = null;
    try {
      const rawError = event.error;
      if (typeof rawError?.stack === "string") {
        stack = rawError.stack;
      } else if (typeof rawError?.wrappedJSObject?.stack === "string") {
        stack = rawError.wrappedJSObject.stack;
      }
    } catch (_error) {
      // Cross-realm and opaque error objects yield no usable stack.
    }
    const frames = parsePageErrorStack(stack);
    if (frames.length === 0) {
      reportDiagnostic(`uncaught ${kind} ${source} ${coordinate(event.lineno)}:${coordinate(event.colno)}`);
      return;
    }
    reportPageError(kind, frames);
  });
  window.addEventListener?.("unhandledrejection", (event) => {
    if (event.isTrusted) reportDiagnostic("unhandled rejection");
  });

  let currentBundle = null;
  let pageBundleClone = null;
  let ready = false;
  let errorCode = null;
  let currentPlan = null;
  let planError = null;

  function deepFreezePageClone(value, seen) {
    if (value === null || typeof value !== "object") {
      return value;
    }
    const visited = seen || new WeakSet();
    if (visited.has(value)) {
      return value;
    }
    visited.add(value);
    for (const key of Object.keys(value)) {
      deepFreezePageClone(value[key], visited);
    }
    return Object.freeze(value);
  }

  function isSafeFolder(folder) {
    return typeof folder === "string" &&
      /^[A-Za-z0-9_-]{1,128}$/.test(folder) &&
      !folder.toLowerCase().startsWith("blizzard_");
  }

  function isSafeRelativePath(path) {
    if (typeof path !== "string" || path.length === 0 || path.length > MAX_RUNTIME_PATH_CHARS) {
      return false;
    }
    if (path.startsWith("/") || path.includes("\\") || /[\u0000-\u001f\u007f-\u009f:]/.test(path)) {
      return false;
    }
    return path.split("/").every((part) => part.length > 0 && part !== "." && part !== "..");
  }

  function requireResponse(response, expectedType) {
    if (response && response.type === "error" && typeof response.error === "string") {
      throw new Error(response.error);
    }
    if (!response || response.type !== expectedType) {
      throw new Error("invalidResponse");
    }
    return response;
  }

  function decodeBase64Chunk(encoded, expectedLength) {
    if (typeof encoded !== "string" ||
        encoded.length > 4 * Math.ceil(MAX_FILE_CHUNK_BYTES / 3) + 4 ||
        !/^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/.test(encoded)) {
      throw new Error("invalidResponse");
    }
    let binary;
    try {
      binary = atob(encoded);
    } catch (_error) {
      throw new Error("invalidResponse");
    }
    if (binary.length !== expectedLength) {
      throw new Error("invalidResponse");
    }
    const bytes = new Uint8Array(binary.length);
    for (let index = 0; index < binary.length; index += 1) {
      bytes[index] = binary.charCodeAt(index);
    }
    return bytes;
  }

  function encodeBase64(bytes) {
    let encoded = "";
    const base64SegmentBytes = 0x3fff;
    for (let offset = 0; offset < bytes.length; offset += base64SegmentBytes) {
      const segment = bytes.subarray(offset, Math.min(offset + base64SegmentBytes, bytes.length));
      let binary = "";
      for (let index = 0; index < segment.length; index += 1) {
        binary += String.fromCharCode(segment[index]);
      }
      encoded += btoa(binary);
    }
    return encoded;
  }

  async function requestNative(type, fields, expectedType) {
    const response = await browser.runtime.sendMessage(Object.assign({}, fields, { type: type }));
    return requireResponse(response, expectedType);
  }

  async function readAddonFile(revision, descriptor) {
    const bytes = new Uint8Array(descriptor.sizeBytes);
    let offset = 0;
    while (offset < descriptor.sizeBytes) {
      const response = await requestNative(
        "getFileChunk",
        {
          revision: revision,
          folder: descriptor.folder,
          path: descriptor.path,
          offset: String(offset)
        },
        "fileChunk"
      );
      if (response.revision !== revision ||
          response.folder !== descriptor.folder ||
          response.path !== descriptor.path ||
          response.offset !== offset ||
          response.totalBytes !== descriptor.sizeBytes) {
        throw new Error("invalidResponse");
      }
      const expectedLength = Math.min(MAX_FILE_CHUNK_BYTES, descriptor.sizeBytes - offset);
      const chunk = decodeBase64Chunk(response.data, expectedLength);
      if (response.done !== (offset + chunk.length === descriptor.sizeBytes)) {
        throw new Error("invalidResponse");
      }
      bytes.set(chunk, offset);
      offset += chunk.length;
    }
    // Each native chunk is independently padded base64; decode, validate and reassemble bytes
    // before encoding the complete file once for the page-side bundle contract.
    return encodeBase64(bytes);
  }

  async function getAddonBundle() {
    const info = await requestNative("getBundleInfo", {}, "bundleInfo");
    if (typeof info.revision !== "string" || !/^[a-f0-9]{64}$/.test(info.revision) ||
        typeof info.sourceRevision !== "string" || !/^[A-Za-z0-9._-]{1,128}$/.test(info.sourceRevision) ||
        !Array.isArray(info.addons) || info.addons.length > MAX_RUNTIME_ADDONS ||
        !Number.isSafeInteger(info.fileCount) || info.fileCount < 0 || info.fileCount > MAX_RUNTIME_FILES ||
        !Number.isSafeInteger(info.totalBytes) || info.totalBytes < 0 || info.totalBytes > MAX_RUNTIME_BUNDLE_BYTES ||
        !Number.isSafeInteger(info.pageCount) ||
        info.pageCount !== Math.ceil(info.fileCount / MAX_MANIFEST_PAGE_ITEMS) ||
        info.pageSize !== MAX_MANIFEST_PAGE_ITEMS ||
        info.chunkBytes !== MAX_FILE_CHUNK_BYTES) {
      throw new Error("invalidResponse");
    }

    const addonMap = new Map();
    const seenFolders = new Set();
    for (const folder of info.addons) {
      const normalized = typeof folder === "string" ? folder.toLowerCase() : "";
      if (!isSafeFolder(folder) || seenFolders.has(normalized)) {
        throw new Error("invalidResponse");
      }
      seenFolders.add(normalized);
      addonMap.set(folder, { folder: folder, files: Object.create(null) });
    }

    const seenFiles = new Set();
    let listedFiles = 0;
    let listedBytes = 0;
    for (let page = 0; page < info.pageCount; page += 1) {
      const response = await requestNative(
        "getBundleManifestPage",
        { revision: info.revision, page: String(page) },
        "bundleManifestPage"
      );
      if (response.revision !== info.revision ||
          response.page !== page ||
          !Array.isArray(response.files) ||
          response.files.length > MAX_MANIFEST_PAGE_ITEMS) {
        throw new Error("invalidResponse");
      }
      for (const descriptor of response.files) {
        if (!descriptor || !isSafeFolder(descriptor.folder) ||
            !isSafeRelativePath(descriptor.path) ||
            !Number.isSafeInteger(descriptor.sizeBytes) ||
            descriptor.sizeBytes < 0 || descriptor.sizeBytes > MAX_RUNTIME_FILE_BYTES ||
            !addonMap.has(descriptor.folder)) {
          throw new Error("invalidResponse");
        }
        const key = descriptor.folder.toLowerCase() + "/" + descriptor.path.toLowerCase();
        if (seenFiles.has(key)) {
          throw new Error("invalidResponse");
        }
        seenFiles.add(key);
        listedFiles += 1;
        listedBytes += descriptor.sizeBytes;
        if (listedFiles > MAX_RUNTIME_FILES || listedBytes > MAX_RUNTIME_BUNDLE_BYTES) {
          throw new Error("payloadTooLarge");
        }
        const encoded = descriptor.sizeBytes === 0
          ? ""
          : await readAddonFile(info.revision, descriptor);
        addonMap.get(descriptor.folder).files[descriptor.path] = encoded;
      }
    }

    if (listedFiles !== info.fileCount || listedBytes !== info.totalBytes) {
      throw new Error("invalidResponse");
    }
    return {
      revision: info.revision,
      addons: Array.from(addonMap.values())
    };
  }

  const BOOTSTRAP_BLOCKED_REASONS = new Set([
    "missingDependencies",
    "dependencyCycle",
    "invalidToc",
    "payloadTooLarge"
  ]);

  /**
   * Fetches and validates the native bootstrap plan (issue #245): per ordered addon the TOC
   * load-file entry points, plus blocked addons with reasons. Every folder must exist in the
   * validated bundle and every load path must be a safe path present in that addon's files.
   * A failure is recorded as a bounded plan error instead of blocking the bundle getters.
   */
  async function fetchBootstrapPlan() {
    try {
      const plan = await requestNative("getBootstrapPlan", {}, "bootstrapPlan");
      if (
        plan.revision !== currentBundle.revision ||
        typeof plan.sourceRevision !== "string" ||
        plan.sourceRevision.length < 1 ||
        plan.sourceRevision.length > 128 ||
        !Array.isArray(plan.addons) ||
        plan.addons.length > MAX_RUNTIME_ADDONS ||
        !Array.isArray(plan.blocked) ||
        plan.blocked.length > MAX_RUNTIME_ADDONS
      ) {
        throw new Error("invalidResponse");
      }
      const bundleAddons = new Map(currentBundle.addons.map((addon) => [addon.folder, addon]));
      const seenFolders = new Set();
      let totalLoadFiles = 0;
      const addons = [];
      for (const entry of plan.addons) {
        if (!entry || !isSafeFolder(entry.folder) || seenFolders.has(entry.folder.toLowerCase())) {
          throw new Error("invalidResponse");
        }
        seenFolders.add(entry.folder.toLowerCase());
        const bundleAddon = bundleAddons.get(entry.folder);
        if (!bundleAddon || !Array.isArray(entry.loadFiles)) {
          throw new Error("invalidResponse");
        }
        totalLoadFiles += entry.loadFiles.length;
        if (totalLoadFiles > 256) {
          throw new Error("invalidResponse");
        }
        const seenPaths = new Set();
        for (const path of entry.loadFiles) {
          if (
            typeof path !== "string" ||
            !isSafeRelativePath(path) ||
            seenPaths.has(path.toLowerCase()) ||
            !(path in bundleAddon.files)
          ) {
            throw new Error("invalidResponse");
          }
          seenPaths.add(path.toLowerCase());
        }
        addons.push({ folder: entry.folder, loadFiles: entry.loadFiles.slice() });
      }
      const blocked = [];
      for (const entry of plan.blocked) {
        if (
          !entry ||
          !isSafeFolder(entry.folder) ||
          !BOOTSTRAP_BLOCKED_REASONS.has(entry.reason)
        ) {
          throw new Error("invalidResponse");
        }
        blocked.push({ folder: entry.folder, reason: entry.reason });
      }
      currentPlan = core.deepFreeze({
        revision: plan.revision,
        addons: core.deepFreeze(addons),
        blocked: core.deepFreeze(blocked)
      });
    } catch (error) {
      const code = typeof error?.message === "string" ? error.message : "unavailable";
      reportDiagnostic("bridge plan_failed");
      planError = code.slice(0, 32);
    }
  }

  function publishToPage() {
    try {
      const targetWindow = window;
      const pageGlobal = window.wrappedJSObject || window;
      const pageBridge = cloneInto(
        {
          getBundle: exportFunction(
            () => {
              if (currentBundle === null) {
                return null;
              }
              // One page-realm clone per payload revision (issue #229): the bundle is deep
              // frozen and read-only, so the same clone is reused until the revision changes.
              if (pageBundleClone === null) {
                // cloneInto uses structured cloning, which does not retain property
                // descriptors. Re-freeze the page-realm copy (including nested file maps) so
                // cached page callers cannot mutate the shared payload.
                pageBundleClone = deepFreezePageClone(cloneInto(currentBundle, targetWindow));
              }
              return pageBundleClone;
            },
            targetWindow,
          ),
          getRevision: exportFunction(
            () => (currentBundle === null ? null : currentBundle.revision),
            targetWindow,
          ),
          getBootstrapPlan: exportFunction(
            () =>
              currentPlan === null
                ? planError === null
                  ? null
                  : cloneInto({ error: planError }, targetWindow)
                : cloneInto(currentPlan, targetWindow),
            targetWindow,
          ),
          getState: exportFunction(
            () => cloneInto({ ready: ready, error: errorCode }, targetWindow),
            targetWindow,
          ),
        },
        targetWindow,
        { cloneFunctions: true },
      );
      Object.defineProperty(pageGlobal, BRIDGE_KEY, {
        value: pageBridge,
        configurable: false,
        enumerable: false,
        writable: false
      });
      return true;
    } catch (_error) {
      return false;
    }
  }

  async function fetchBundle() {
    const startedAt = Date.now();
    let attempt = 0;
    while (Date.now() - startedAt <= MAX_STARTUP_WAIT_MS) {
      try {
        const payload = await getAddonBundle();
        if (!core.validatePayload(payload)) {
          throw new Error("invalidPayload");
        }
        currentBundle = core.deepFreeze(payload);
        pageBundleClone = null;
        ready = true;
        return;
      } catch (error) {
        const code = typeof error?.message === "string" ? error.message : "unavailable";
        if (code !== "unavailable" && code !== "native_unavailable" && code !== "native_disconnected") {
          reportDiagnostic("bridge bundle_failed");
          errorCode = code.slice(0, 32);
          ready = true;
          return;
        }
        const delay = Math.min(250 * (attempt + 1), 2000);
        attempt += 1;
        await new Promise((resolve) => setTimeout(resolve, delay));
      }
    }
    reportDiagnostic("bridge startup_timeout");
    errorCode = "unavailable";
    ready = true;
  }

  const MAX_DIAGNOSTIC_WORKERS = 512;
  const MAX_DIAGNOSTIC_TIMESTAMP_MS = 4102444800000;
  const WORKER_DIAG_STATES = new Set(["booting", "ready", "failed", "terminated"]);

  function boundedTimestamp(value) {
    return Number.isInteger(value) && value >= 0 && value <= MAX_DIAGNOSTIC_TIMESTAMP_MS ? value : 0;
  }

  function boundedCount(value) {
    return Number.isInteger(value) && value >= 0 && value <= 1000000000 ? value : 0;
  }

  function boundedHint(value) {
    return Number.isInteger(value) && value >= 1 && value <= 1024 ? value : null;
  }

  function safeDiagState(value) {
    return typeof value === "string" && WORKER_DIAG_STATES.has(value) ? value : "unknown";
  }

  function safeDiagName(value) {
    if (typeof value !== "string") {
      return "pthread";
    }
    const cleaned = value.replace(/[^A-Za-z0-9._-]/g, "").slice(0, 32);
    return cleaned.length > 0 ? cleaned : "pthread";
  }

  function sanitizeWorkerDiagnostics(snapshot) {
    if (!snapshot || typeof snapshot !== "object" || Array.isArray(snapshot)) {
      return null;
    }
    const rawWorkers = Array.isArray(snapshot.workers) ? snapshot.workers.slice(0, MAX_DIAGNOSTIC_WORKERS) : [];
    const workers = [];
    for (let i = 0; i < rawWorkers.length; i += 1) {
      const raw = rawWorkers[i];
      if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
        continue;
      }
      const id = raw.id;
      if (!Number.isInteger(id) || id < 0 || id > 999999999) {
        continue;
      }
      workers.push({
        id: id,
        name: safeDiagName(raw.name),
        state: safeDiagState(raw.state),
        createdAt: boundedTimestamp(raw.createdAt),
        lastChange: boundedTimestamp(raw.lastChange)
      });
    }
    const rawPressure = snapshot.requestPressure;
    const rawMask = snapshot.mask;
    const rawTotals = snapshot.totals;
    return {
      liveWorkers: boundedCount(snapshot.liveWorkers),
      maxWorkers: boundedCount(snapshot.maxWorkers),
      totals: {
        booted: boundedCount(rawTotals ? rawTotals.booted : undefined),
        failed: boundedCount(rawTotals ? rawTotals.failed : undefined),
        terminated: boundedCount(rawTotals ? rawTotals.terminated : undefined)
      },
      pthreadPool: null,
      hardwareConcurrency: boundedHint(snapshot.hardwareConcurrency),
      requestPressure: rawPressure && typeof rawPressure === "object" && !Array.isArray(rawPressure) ? {
        granted: boundedCount(rawPressure.granted),
        peakGranted: boundedCount(rawPressure.peakGranted),
        queued: boundedCount(rawPressure.queued),
        peakQueued: boundedCount(rawPressure.peakQueued),
        maxInflight: boundedCount(rawPressure.maxInflight),
        maxPending: boundedCount(rawPressure.maxPending)
      } : null,
      mask: rawMask && typeof rawMask === "object" && !Array.isArray(rawMask) ? {
        shared: rawMask.shared === true,
        maskBytes: boundedCount(rawMask.maskBytes),
        maxMaskBytes: boundedCount(rawMask.maxMaskBytes),
        bootsServed: boundedCount(rawMask.bootsServed),
        fallbackCopies: boundedCount(rawMask.fallbackCopies),
        aggregateMaskBytesAllocated: boundedCount(rawMask.aggregateMaskBytesAllocated)
      } : null,
      workers: workers,
      capturedAt: boundedTimestamp(snapshot.capturedAt)
    };
  }

  function handleWorkerDiagnosticsRequest(message) {
    let requestId = null;
    try {
      if (
        !message || typeof message !== "object" || message.type !== "workerDiagnosticsRequest" ||
          typeof message.requestId !== "string" || message.requestId.length === 0 ||
          message.requestId.length > 64
      ) {
        return undefined;
      }
      requestId = message.requestId;
      let snapshot = null;
      try {
        const pageGlobal = window && window.wrappedJSObject ? window.wrappedJSObject : null;
        const overlayCore = pageGlobal ? pageGlobal.__LHAddonWorkerOverlayCore : null;
        if (overlayCore && typeof overlayCore.workerDiagnosticsSnapshot === "function") {
          snapshot = sanitizeWorkerDiagnostics(overlayCore.workerDiagnosticsSnapshot());
        }
      } catch (_error) {
        snapshot = null;
      }
      return Promise.resolve({ type: "workerDiagnostics", requestId: requestId, snapshot: snapshot });
    } catch (_error) {
      return requestId === null
        ? undefined
        : Promise.resolve({ type: "workerDiagnostics", requestId: requestId, snapshot: null });
    }
  }

  try {
    browser.runtime.onMessage?.addListener((message) => handleWorkerDiagnosticsRequest(message));
  } catch (_error) {
    // Diagnostics pull is optional; never interrupt bridge installation.
  }

  if (!publishToPage()) {
    reportDiagnostic("bridge publish_failed");
    return;
  }
  fetchBundle().then(() => {
    if (currentBundle !== null) {
      return fetchBootstrapPlan();
    }
    return undefined;
  });
})();
