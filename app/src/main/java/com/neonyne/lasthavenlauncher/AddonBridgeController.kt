package com.neonyne.lasthavenlauncher

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import java.util.LinkedHashMap
import java.util.concurrent.Executor
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

/**
 * Android boundary for the bundled addon-bridge WebExtension (issue #167).
 *
 * The controller installs only the launcher-owned built-in extension, validates every native sender
 * through [AddonBridgePolicy], and serves read-only metadata/file chunks from the Phase A
 * app-private library. The composition root binds it to the live game session before navigation. It
 * never enables addons, writes library files or activates runtime interception. Issue #170 owns
 * same-session Addon Manager navigation and page-world refresh.
 *
 * Snapshot and file reads run on [worker]. Native responses are bounded; large payloads are exposed
 * only through revision-bound manifest pages and one bounded file chunk at a time.
 */
@MainThread
internal class AddonBridgeController(
  private val snapshotProvider: () -> AddonLibrarySnapshot,
  private val payloadProvider: AddonRuntimePayloadProvider,
  private val worker: Executor,
  private val reportDiagnostic: (String) -> Unit,
) : WorkerDiagnosticsProvider {
  private data class PendingPortRequest(
    val port: WebExtension.Port,
    val generation: Long,
    val timeout: Runnable,
  )

  private val mainHandler = Handler(Looper.getMainLooper())
  private var runtime: GeckoRuntime? = null
  private var bridgeExtension: WebExtension? = null
  private var installInFlight = false
  private var pendingInstallation: GeckoResult<WebExtension>? = null
  private var addonSystemEnabled = true
  private var deactivationInFlight = false
  private val deactivationCallbacks = mutableListOf<(Boolean) -> Unit>()
  private val installationCallbacks = mutableListOf<(Boolean) -> Unit>()
  private var installationGeneration = 0L
  private var snapshotGeneration = 0L
  private var snapshotInFlight = false
  private val snapshotCallbacks = mutableListOf<(Boolean) -> Unit>()
  private var requestGeneration = 0L
  private var gameSession: GeckoSession? = null
  private val pendingRequests = LinkedHashMap<String, PendingPortRequest>()
  private val connectedPorts = mutableListOf<WebExtension.Port>()
  private var workerDiagInFlight = false
  private var pendingWorkerDiagRequestId: String? = null
  private var workerDiagTimeout: Runnable? = null
  private var workerDiagSequence = 0L
  private val workerDiagCallbacks = mutableListOf<(WorkerDiagnosticsSnapshot?) -> Unit>()

  @Volatile private var cachedSnapshot: AddonLibrarySnapshot? = null
  @Volatile private var cachedPayloadManifest: AddonRuntimePayloadProvider.Manifest? = null
  @Volatile private var payloadErrorCode: String? = null

  /** Refreshes the validated payload before a new game navigation can request it. */
  fun refreshSnapshot(requireFresh: Boolean = false, onComplete: (Boolean) -> Unit = {}) {
    if (!addonSystemEnabled || deactivationInFlight) {
      onComplete(false)
      return
    }
    if (requireFresh && snapshotInFlight) {
      // An earlier read may have captured the library before the latest addon changes.
      snapshotCallbacks += { refreshSnapshot(onComplete = onComplete) }
      return
    }
    snapshotCallbacks += onComplete
    if (snapshotInFlight) return

    snapshotInFlight = true
    val generation = ++snapshotGeneration
    try {
      worker.execute {
        val snapshotResult = runCatching(snapshotProvider)
        val snapshot = snapshotResult.getOrNull()
        val manifestResult = snapshot?.let { value ->
          runCatching { payloadProvider.buildManifest(value) }
        }
        mainHandler.post {
          if (generation != snapshotGeneration) return@post
          val manifest = manifestResult?.getOrNull()
          if (cachedPayloadManifest?.revision != manifest?.revision) {
            requestGeneration += 1
            clearPendingRequests()
          }
          cachedSnapshot = snapshot
          cachedPayloadManifest = manifest
          payloadErrorCode =
            when {
              snapshot == null -> "unavailable"
              manifest != null -> null
              else ->
                (manifestResult?.exceptionOrNull() as? AddonRuntimePayloadException)?.code
                  ?: "unavailable"
            }
          completeSnapshot(manifest != null)
        }
      }
    } catch (_: Exception) {
      mainHandler.post {
        if (generation != snapshotGeneration) return@post
        requestGeneration += 1
        clearPendingRequests()
        cachedSnapshot = null
        cachedPayloadManifest = null
        payloadErrorCode = "unavailable"
        completeSnapshot(false)
      }
    }
  }

  private fun completeSnapshot(available: Boolean) {
    snapshotInFlight = false
    val callbacks = snapshotCallbacks.toList()
    snapshotCallbacks.clear()
    callbacks.forEach { callback -> callback(available) }
  }

  /**
   * Records the live game session for sender identity checks and drops every resource bound to a
   * previous session (issue #183): pending chunk reads are cleared, the request generation advances
   * so late callbacks from the old session are rejected, and ports held for the old session are
   * disconnected so they cannot occupy the one-connection limit. Repeated calls with the same
   * session instance are idempotent and keep an active connection intact.
   */
  fun setGameSession(session: GeckoSession?) {
    if (!addonSystemEnabled || deactivationInFlight) {
      gameSession = null
      return
    }
    if (session === gameSession) return
    gameSession = session
    requestGeneration += 1
    clearPendingRequests()
    disconnectAllPorts()
  }

  /** Installs the bundled extension before game navigation and reports completion on main. */
  fun ensureInstalled(context: Context, onComplete: (Boolean) -> Unit = {}) {
    if (!addonSystemEnabled || deactivationInFlight) {
      onComplete(false)
      return
    }
    if (bridgeExtension != null) {
      onComplete(true)
      return
    }
    installationCallbacks += onComplete
    if (installInFlight) return

    installInFlight = true
    val generation = installationGeneration
    val currentRuntime =
      try {
        runtime ?: GeckoRuntimeProvider.get(context).also { runtime = it }
      } catch (_: Exception) {
        Diagnostics.error(
          context,
          TAG,
          "bridge runtime_failed",
        )
        completeInstallation(false)
        return
      }
    val installation =
      try {
        currentRuntime.webExtensionController.ensureBuiltIn(
          AddonBridgePolicy.BUILTIN_LOCATION_URI,
          AddonBridgePolicy.BRIDGE_EXTENSION_ID,
        )
      } catch (_: Exception) {
        Diagnostics.error(context, TAG, "bridge install_failed")
        completeInstallation(false)
        return
      }
    pendingInstallation = installation
    installation.accept(
      { extension ->
        mainHandler.post {
          if (pendingInstallation === installation) pendingInstallation = null
          if (generation != installationGeneration) {
            if (deactivationInFlight) {
              if (extension != null) {
                uninstallExtension(context, extension) { success -> finishDeactivation(success) }
              } else {
                finishDeactivation(true)
              }
            }
            return@post
          }
          var installed = bridgeExtension != null
          if (extension != null && bridgeExtension == null) {
            try {
              extension.setMessageDelegate(messageDelegate, AddonBridgePolicy.NATIVE_MESSAGING_NAME)
              bridgeExtension = extension
              installed = true
            } catch (_: Exception) {
              Diagnostics.error(
                context,
                TAG,
                "bridge delegate_failed",
              )
            }
          } else if (extension == null) {
            Diagnostics.error(
              context,
              TAG,
              "bridge missing_extension",
            )
          }
          if (installed) {
            refreshSnapshot { completeInstallation(true) }
          } else {
            completeInstallation(false)
          }
        }
      },
      { _ ->
        mainHandler.post {
          if (pendingInstallation === installation) pendingInstallation = null
          if (generation != installationGeneration) {
            if (deactivationInFlight) finishDeactivation(true)
            return@post
          }
          Diagnostics.error(
            context,
            TAG,
            "bridge install_failed",
          )
          completeInstallation(false)
        }
      },
    )
  }

  private fun completeInstallation(installed: Boolean) {
    installInFlight = false
    val callbacks = installationCallbacks.toList()
    installationCallbacks.clear()
    callbacks.forEach { callback -> callback(installed) }
  }

  /** Re-enable bridge installation for the next safe game load or reload. */
  fun activate() {
    addonSystemEnabled = true
  }

  val isDeactivating: Boolean
    get() = deactivationInFlight

  /**
   * Renders the bridge inert for a disabled addon system (issue #350). It waits for any in-flight
   * installation, uninstalls a previously persisted built-in extension, and reports completion only
   * after GeckoView confirms removal. Addon library files and the GeckoView profile are untouched.
   */
  fun deactivate(context: Context, onComplete: (Boolean) -> Unit = {}) {
    addonSystemEnabled = false
    deactivationCallbacks += onComplete
    if (deactivationInFlight) return

    deactivationInFlight = true
    installationGeneration += 1
    snapshotGeneration += 1
    snapshotInFlight = false
    requestGeneration += 1
    val installed = bridgeExtension
    bridgeExtension = null
    if (installed != null || pendingInstallation == null) {
      completeInstallation(false)
    } else {
      failInstallationCallbacks()
    }
    completeSnapshot(false)
    cachedSnapshot = null
    cachedPayloadManifest = null
    payloadErrorCode = "unavailable"
    try {
      installed?.setMessageDelegate(null, AddonBridgePolicy.NATIVE_MESSAGING_NAME)
    } catch (_: Exception) {
      Diagnostics.warn(context, TAG, "bridge deactivate_failed")
    }
    disconnectAllPorts()
    clearPendingRequests()
    completeWorkerDiagnostics(null)
    gameSession = null

    if (installed != null) {
      uninstallExtension(context, installed) { success -> finishDeactivation(success) }
    } else if (pendingInstallation == null) {
      uninstallPersistedExtension(context)
    }
  }

  private fun failInstallationCallbacks() {
    val callbacks = installationCallbacks.toList()
    installationCallbacks.clear()
    callbacks.forEach { callback -> callback(false) }
  }

  private fun uninstallPersistedExtension(context: Context) {
    val currentRuntime =
      try {
        runtime ?: GeckoRuntimeProvider.get(context).also { runtime = it }
      } catch (_: Exception) {
        Diagnostics.warn(context, TAG, "bridge deactivate_failed")
        finishDeactivation(false)
        return
      }
    currentRuntime.webExtensionController
      .list()
      .accept(
        { extensions ->
          mainHandler.post {
            if (!deactivationInFlight) return@post
            val installed = extensions?.firstOrNull {
              it.id == AddonBridgePolicy.BRIDGE_EXTENSION_ID
            }
            if (installed == null) {
              finishDeactivation(true)
            } else {
              try {
                installed.setMessageDelegate(null, AddonBridgePolicy.NATIVE_MESSAGING_NAME)
              } catch (_: Exception) {
                Diagnostics.warn(context, TAG, "bridge deactivate_failed")
              }
              uninstallExtension(context, installed) { success ->
                finishDeactivation(success)
              }
            }
          }
        },
        { _ ->
          mainHandler.post {
            Diagnostics.warn(context, TAG, "bridge deactivate_failed")
            finishDeactivation(false)
          }
        },
      )
  }

  private fun uninstallExtension(
    context: Context,
    extension: WebExtension,
    onComplete: (Boolean) -> Unit,
  ) {
    val currentRuntime = runtime
    if (currentRuntime == null) {
      Diagnostics.warn(context, TAG, "bridge deactivate_failed")
      onComplete(false)
      return
    }
    try {
      currentRuntime.webExtensionController
        .uninstall(extension)
        .accept(
          { mainHandler.post { onComplete(true) } },
          { _ ->
            mainHandler.post {
              Diagnostics.warn(context, TAG, "bridge deactivate_failed")
              onComplete(false)
            }
          },
        )
    } catch (_: Exception) {
      Diagnostics.warn(context, TAG, "bridge deactivate_failed")
      onComplete(false)
    }
  }

  private fun finishDeactivation(success: Boolean) {
    deactivationInFlight = false
    installInFlight = false
    pendingInstallation = null
    val callbacks = deactivationCallbacks.toList()
    deactivationCallbacks.clear()
    callbacks.forEach { callback -> callback(success) }
  }

  /** Detaches the delegate and drops all session/port/pending state. */
  fun teardown() {
    installationGeneration += 1
    snapshotGeneration += 1
    snapshotInFlight = false
    snapshotCallbacks.clear()
    requestGeneration += 1
    installInFlight = false
    installationCallbacks.clear()
    cachedSnapshot = null
    cachedPayloadManifest = null
    payloadErrorCode = "unavailable"
    bridgeExtension?.setMessageDelegate(null, AddonBridgePolicy.NATIVE_MESSAGING_NAME)
    bridgeExtension = null
    disconnectAllPorts()
    clearPendingRequests()
    completeWorkerDiagnostics(null)
    gameSession = null
  }

  /** Requests one bounded worker diagnostics snapshot from the connected game page. */
  override fun requestWorkerDiagnostics(onResult: (WorkerDiagnosticsSnapshot?) -> Unit) {
    if (gameSession == null || connectedPorts.isEmpty()) {
      onResult(null)
      return
    }
    workerDiagCallbacks += onResult
    if (workerDiagInFlight) return
    workerDiagInFlight = true
    workerDiagSequence += 1
    val requestId = "native-worker-diag-$workerDiagSequence"
    pendingWorkerDiagRequestId = requestId
    val timeout = Runnable {
      if (pendingWorkerDiagRequestId != requestId) return@Runnable
      completeWorkerDiagnostics(null)
    }
    workerDiagTimeout = timeout
    mainHandler.postDelayed(timeout, WORKER_DIAGNOSTICS_TIMEOUT_MS)
    var posted = false
    connectedPorts.toList().forEach { port ->
      try {
        port.postMessage(
          JSONObject().put("type", "workerDiagnosticsRequest").put("requestId", requestId),
        )
        posted = true
      } catch (_: Exception) {}
    }
    if (!posted) completeWorkerDiagnostics(null)
  }

  private fun handleWorkerDiagnosticsResponse(message: JSONObject) {
    val requestId = pendingWorkerDiagRequestId ?: return
    if (message.optString("requestId") != requestId) return
    val snapshot = if (message.isNull("snapshot")) null else message.opt("snapshot")
    completeWorkerDiagnostics(WorkerDiagnosticsParser.parse(jsonToValue(snapshot)))
  }

  private fun completeWorkerDiagnostics(snapshot: WorkerDiagnosticsSnapshot?) {
    if (pendingWorkerDiagRequestId == null && workerDiagCallbacks.isEmpty()) return
    workerDiagInFlight = false
    pendingWorkerDiagRequestId = null
    workerDiagTimeout?.let { mainHandler.removeCallbacks(it) }
    workerDiagTimeout = null
    val callbacks = workerDiagCallbacks.toList()
    workerDiagCallbacks.clear()
    callbacks.forEach { callback -> callback(snapshot) }
  }

  private fun jsonToValue(value: Any?): Any? =
    when (value) {
      is JSONObject -> {
        val fields = LinkedHashMap<String, Any?>()
        val keys = value.keys()
        while (keys.hasNext()) {
          val key = keys.next()
          fields[key] = jsonToValue(value.opt(key))
        }
        fields
      }
      is JSONArray -> {
        val items = ArrayList<Any?>(value.length())
        for (index in 0 until value.length()) items += jsonToValue(value.opt(index))
        items
      }
      else -> value
    }

  private fun disconnectAllPorts() {
    val portsToDisconnect = connectedPorts.toList()
    connectedPorts.clear()
    portsToDisconnect.forEach { it.disconnect() }
  }

  private fun clearPendingRequests() {
    pendingRequests.values.forEach { mainHandler.removeCallbacks(it.timeout) }
    pendingRequests.clear()
  }

  private fun registerPendingRequest(
    requestId: String,
    port: WebExtension.Port,
    generation: Long,
  ): PendingPortRequest? {
    if (requestId in pendingRequests) return null
    if (!AddonBridgeTimeoutPolicy.canAcceptPendingRequest(pendingRequests.size)) return null

    lateinit var pending: PendingPortRequest
    val timeout = Runnable {
      if (pendingRequests[requestId] !== pending) return@Runnable
      pendingRequests.remove(requestId)
      if (generation == requestGeneration && connectedPorts.contains(port)) {
        postPortResponse(
          port,
          AddonBridgeProtocol.error(requestId, "timeout") ?: return@Runnable,
        )
      }
    }
    pending = PendingPortRequest(port, generation, timeout)
    pendingRequests[requestId] = pending
    mainHandler.postDelayed(timeout, AddonBridgeTimeoutPolicy.REQUEST_TIMEOUT_MS)
    return pending
  }

  private fun completePendingRequest(requestId: String, pending: PendingPortRequest) {
    if (pendingRequests[requestId] === pending) {
      pendingRequests.remove(requestId)
      mainHandler.removeCallbacks(pending.timeout)
    }
  }

  private fun toFlatFields(message: Any?): Map<String, Any?>? {
    val json = message as? JSONObject ?: return null
    if (json.length() !in 2..AddonBridgeProtocol.MAX_MESSAGE_FIELDS) return null
    val fields = LinkedHashMap<String, Any?>()
    for (key in json.keys()) {
      if (
        key !in
          setOf(
            AddonBridgeProtocol.KEY_TYPE,
            AddonBridgeProtocol.KEY_REQUEST_ID,
            AddonBridgeProtocol.KEY_REVISION,
            AddonBridgeProtocol.KEY_PAGE,
            AddonBridgeProtocol.KEY_FOLDER,
            AddonBridgeProtocol.KEY_PATH,
            AddonBridgeProtocol.KEY_OFFSET,
          )
      ) {
        return null
      }
      val value = json.opt(key) as? String ?: return null
      val maxLength =
        when (key) {
          AddonBridgeProtocol.KEY_REQUEST_ID -> AddonBridgeProtocol.MAX_REQUEST_ID_CHARS
          AddonBridgeProtocol.KEY_PATH -> AddonBridgeProtocol.MAX_RUNTIME_PATH_CHARS
          else -> AddonBridgeProtocol.MAX_ITEM_CHARS
        }
      if (value.length > maxLength) return null
      fields[key] = value
    }
    return fields
  }

  /** Builds a synchronous, bounded response for metadata and manifest-page requests. */
  private fun buildResponse(
    request: AddonBridgeProtocol.AddonBridgeRequest,
  ): AddonBridgeProtocol.AddonBridgeResponse? {
    return when (request.type) {
      "ping" -> AddonBridgeProtocol.ack(request.requestId)
      "listAddons" -> {
        val snapshot =
          cachedSnapshot ?: return AddonBridgeProtocol.error(request.requestId, "unavailable")
        val summaries =
          snapshot.addons.map {
            AddonBridgeProtocol.AddonSummary(it.folder, it.version, it.enabled)
          }
        AddonBridgeProtocol.addonList(request.requestId, snapshot.revision, summaries)
          ?: AddonBridgeProtocol.error(request.requestId, "tooManyAddons")
      }
      "getLoadOrder" -> {
        val snapshot =
          cachedSnapshot ?: return AddonBridgeProtocol.error(request.requestId, "unavailable")
        val manifest =
          cachedPayloadManifest
            ?: return AddonBridgeProtocol.error(
              request.requestId,
              payloadErrorCode ?: "unavailable",
            )
        val plan = AddonRuntimePlanner.plan(snapshot)
        AddonBridgeProtocol.loadOrder(
          request.requestId,
          manifest.revision,
          manifest.addonFolders,
          plan.blockedAddons.keys.toList() + manifest.blockedAtRuntime.keys,
        ) ?: AddonBridgeProtocol.error(request.requestId, "tooManyAddons")
      }
      "getBundleInfo" -> {
        val manifest =
          cachedPayloadManifest
            ?: return AddonBridgeProtocol.error(
              request.requestId,
              payloadErrorCode ?: "unavailable",
            )
        AddonBridgeProtocol.bundleInfo(request.requestId, manifest)
          ?: AddonBridgeProtocol.error(request.requestId, "payloadTooLarge")
      }
      "getBundleManifestPage" -> {
        val manifest =
          cachedPayloadManifest
            ?: return AddonBridgeProtocol.error(
              request.requestId,
              payloadErrorCode ?: "unavailable",
            )
        if (request.revision != manifest.revision) {
          return AddonBridgeProtocol.error(request.requestId, "staleRevision")
        }
        val files = runCatching {
          payloadProvider.page(manifest, request.page ?: -1)
        }
          .getOrElse {
            val code = (it as? AddonRuntimePayloadException)?.code ?: "invalidRequest"
            return AddonBridgeProtocol.error(request.requestId, code)
          }
        AddonBridgeProtocol.manifestPage(
          request.requestId,
          manifest,
          request.page ?: -1,
          files,
        ) ?: AddonBridgeProtocol.error(request.requestId, "invalidRequest")
      }
      "getFileChunk" -> AddonBridgeProtocol.error(request.requestId, "unsupported")
      else -> AddonBridgeProtocol.error(request.requestId, "unsupported")
    }
  }

  private fun responseFields(
    response: AddonBridgeProtocol.AddonBridgeResponse,
  ): Map<String, Any?>? {
    val fields = response.toFields()
    val encodedBytes = JSONObject(fields).toString().toByteArray(Charsets.UTF_8).size
    if (!AddonBridgeProtocol.isResponseWithinByteLimit(encodedBytes)) return null
    return fields
  }

  private fun respond(request: AddonBridgeProtocol.AddonBridgeRequest): Map<String, Any?>? {
    val response = buildResponse(request) ?: return null
    return responseFields(response)
      ?: AddonBridgeProtocol.error(request.requestId, "payloadTooLarge")?.toFields()
  }

  private fun postPortResponse(
    port: WebExtension.Port,
    response: AddonBridgeProtocol.AddonBridgeResponse,
  ) {
    val fields =
      responseFields(response)
        ?: AddonBridgeProtocol.error(response.requestId, "payloadTooLarge")?.toFields()
        ?: return
    try {
      port.postMessage(JSONObject(fields))
    } catch (_: Exception) {
      port.disconnect()
    }
  }

  private fun sendPortError(port: WebExtension.Port, requestId: String, code: String) {
    AddonBridgeProtocol.error(requestId, code)?.let { postPortResponse(port, it) }
  }

  private fun handleFileChunk(
    request: AddonBridgeProtocol.AddonBridgeRequest,
    port: WebExtension.Port,
  ) {
    val manifest =
      cachedPayloadManifest
        ?: run {
          sendPortError(port, request.requestId, payloadErrorCode ?: "unavailable")
          return
        }
    if (request.revision != manifest.revision) {
      sendPortError(port, request.requestId, "staleRevision")
      return
    }
    val folder = request.folder ?: return
    val path = request.path ?: return
    val offset = request.offset ?: return
    val generation = requestGeneration
    val pending = registerPendingRequest(request.requestId, port, generation)
    if (pending == null) {
      port.disconnect()
      return
    }

    try {
      worker.execute {
        val response = runCatching {
          val bytes = payloadProvider.readChunk(manifest, folder, path, offset)
          AddonBridgeProtocol.fileChunk(
            request.requestId,
            manifest,
            folder,
            path,
            offset,
            bytes,
          ) ?: throw AddonRuntimePayloadException("invalidRequest")
        }
          .getOrElse { error ->
            AddonBridgeProtocol.error(
              request.requestId,
              (error as? AddonRuntimePayloadException)?.code ?: "readFailed",
            )
          }
        mainHandler.post {
          if (pendingRequests[request.requestId] !== pending) return@post
          completePendingRequest(request.requestId, pending)
          if (
            pending.generation != requestGeneration ||
              generation != requestGeneration ||
              !connectedPorts.contains(port)
          ) {
            return@post
          }
          response?.let { postPortResponse(port, it) }
        }
      }
    } catch (_: Exception) {
      completePendingRequest(request.requestId, pending)
      sendPortError(port, request.requestId, "unavailable")
    }
  }

  /**
   * Serves the validated manifest's entry points through the pending-request and generation guards.
   */
  private fun handleBootstrapPlan(
    request: AddonBridgeProtocol.AddonBridgeRequest,
    port: WebExtension.Port,
  ) {
    val snapshot =
      cachedSnapshot
        ?: run {
          sendPortError(port, request.requestId, "unavailable")
          return
        }
    val manifest =
      cachedPayloadManifest
        ?: run {
          sendPortError(port, request.requestId, payloadErrorCode ?: "unavailable")
          return
        }
    val generation = requestGeneration
    val pending = registerPendingRequest(request.requestId, port, generation)
    if (pending == null) {
      port.disconnect()
      return
    }

    try {
      worker.execute {
        val response = runCatching {
          val plan = AddonRuntimePlanner.plan(snapshot)
          val entries =
            manifest.entryPoints.map { (folder, paths) ->
              AddonBridgeProtocol.BootstrapAddonEntry(folder, paths)
            }
          val blocked =
            plan.blockedAddons.map { (folder, reason) ->
              AddonBridgeProtocol.BlockedAddon(folder, blockedReasonCode(reason))
            } +
              manifest.blockedAtRuntime.map { (folder, reason) ->
                AddonBridgeProtocol.BlockedAddon(folder, reason)
              }
          AddonBridgeProtocol.bootstrapPlan(
            request.requestId,
            manifest.revision,
            manifest.sourceRevision,
            entries,
            blocked,
          )
        }
          .getOrNull()
        mainHandler.post {
          if (pendingRequests[request.requestId] !== pending) return@post
          completePendingRequest(request.requestId, pending)
          if (
            pending.generation != requestGeneration ||
              generation != requestGeneration ||
              !connectedPorts.contains(port)
          ) {
            return@post
          }
          if (response == null) {
            sendPortError(port, request.requestId, "payloadTooLarge")
          } else {
            postPortResponse(port, response)
          }
        }
      }
    } catch (_: Exception) {
      completePendingRequest(request.requestId, pending)
      sendPortError(port, request.requestId, "unavailable")
    }
  }

  private fun blockedReasonCode(reason: AddonBlockedReason): String =
    when (reason) {
      is AddonBlockedReason.MissingDependencies -> "missingDependencies"
      AddonBlockedReason.DependencyCycle -> "dependencyCycle"
      is AddonBlockedReason.TooLarge -> "payloadTooLarge"
    }

  private fun senderAllowed(sender: WebExtension.MessageSender?): Boolean {
    if (sender == null) return false
    val extension = sender.webExtension
    return AddonBridgePolicy.allowsSender(
      extensionId = extension?.id,
      isBuiltIn = extension?.isBuiltIn,
      environmentType = sender.environmentType,
      senderUrl = sender.url,
      senderSession = sender.session,
      expectedSession = gameSession,
    )
  }

  private val messageDelegate =
    object : WebExtension.MessageDelegate {
      override fun onMessage(
        nativeApp: String,
        message: Any,
        sender: WebExtension.MessageSender,
      ): GeckoResult<Any> {
        if (
          !addonSystemEnabled ||
            deactivationInFlight ||
            nativeApp != AddonBridgePolicy.NATIVE_MESSAGING_NAME ||
            !senderAllowed(sender)
        ) {
          return GeckoResult.fromValue(null)
        }
        val fields = toFlatFields(message) ?: return GeckoResult.fromValue(null)
        val request = AddonBridgeProtocol.parse(fields) ?: return GeckoResult.fromValue(null)
        val response = respond(request) ?: return GeckoResult.fromValue(null)
        return GeckoResult.fromValue(JSONObject(response))
      }

      override fun onConnect(port: WebExtension.Port) {
        if (
          !addonSystemEnabled ||
            deactivationInFlight ||
            !senderAllowed(port.sender) ||
            !AddonBridgeTimeoutPolicy.canAcceptConnection(connectedPorts.size)
        ) {
          port.disconnect()
          return
        }
        port.setDelegate(portDelegate)
        connectedPorts += port
      }
    }

  private val portDelegate =
    object : WebExtension.PortDelegate {
      override fun onPortMessage(message: Any, port: WebExtension.Port) {
        if (!addonSystemEnabled || deactivationInFlight || !senderAllowed(port.sender)) {
          port.disconnect()
          return
        }
        if (message is JSONObject && message.opt("type") == "workerDiagnostics") {
          handleWorkerDiagnosticsResponse(message)
          return
        }
        if (message is JSONObject && message.opt("type") == "startupDiagnostic") {
          val detail = message.opt("detail") as? String
          if (message.length() == 2 && detail != null && port in connectedPorts) {
            reportDiagnostic(detail)
          }
          return
        }
        val fields = toFlatFields(message) ?: return
        val request = AddonBridgeProtocol.parse(fields) ?: return
        if (request.type == "getFileChunk") {
          handleFileChunk(request, port)
        } else if (request.type == "getBootstrapPlan") {
          handleBootstrapPlan(request, port)
        } else {
          val response = respond(request)
          if (response != null) {
            try {
              port.postMessage(JSONObject(response))
            } catch (_: Exception) {
              port.disconnect()
            }
          }
        }
      }

      override fun onDisconnect(port: WebExtension.Port) {
        if (connectedPorts.remove(port) && addonSystemEnabled && !deactivationInFlight) {
          reportDiagnostic("bridge port_disconnected")
        }
        val abandoned = pendingRequests.filterValues { it.port === port }.toMap()
        for ((requestId, pending) in abandoned) {
          completePendingRequest(requestId, pending)
        }
      }
    }

  private companion object {
    const val TAG = "AddonBridge"
    const val WORKER_DIAGNOSTICS_TIMEOUT_MS = 3000L
  }
}
