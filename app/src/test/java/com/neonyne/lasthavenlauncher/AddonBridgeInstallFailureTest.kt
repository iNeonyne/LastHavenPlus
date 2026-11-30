package com.neonyne.lasthavenlauncher

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the bridge install lifecycle's fail-closed paths (issue #167): every installation failure
 * must notify all queued callers, and port connections/messages must revalidate their sender.
 *
 * These are source-contract tests, not GeckoView runtime tests. Physical ARM64 verification remains
 * a separate acceptance requirement.
 */
class AddonBridgeInstallFailureTest {
  private val sourceRoot =
    File("src/main/java").takeIf { it.isDirectory } ?: File("app/src/main/java")

  private fun controllerSource(): String =
    File(sourceRoot, "com/neonyne/lasthavenlauncher/AddonBridgeController.kt").readText()

  @Test
  fun `every install failure path notifies all queued callers with false`() {
    val source = controllerSource()
    val ensureInstalled =
      source.substringAfter("fun ensureInstalled(").substringBefore("fun teardown")

    assertTrue(
      "runtime initialization failure must fail closed",
      ensureInstalled.contains(
        "\"bridge runtime_failed\"",
      ) &&
        ensureInstalled
          .substringAfter("\"bridge runtime_failed\"")
          .substringBefore("val installation =")
          .contains("completeInstallation(false)"),
    )
    assertTrue(
      "ensureBuiltIn failure must fail closed",
      ensureInstalled.contains("\"bridge install_failed\"") &&
        ensureInstalled
          .substringAfter("\"bridge install_failed\"")
          .substringBefore("installation.accept(")
          .contains("completeInstallation(false)"),
    )
    val acceptBlock = ensureInstalled.substringAfter("installation.accept(")
    val rejectionBlock = acceptBlock.substringAfter("{ _ ->")
    assertTrue(
      "rejected installation must fail closed",
      rejectionBlock.contains("completeInstallation(false)"),
    )
    assertTrue(
      "a null extension result must fail closed",
      acceptBlock.contains("extension == null") &&
        acceptBlock.contains("\"bridge missing_extension\""),
    )
    assertTrue(
      "delegate registration failure must fail closed",
      acceptBlock.contains(
        "\"bridge delegate_failed\"",
      ),
    )

    val completion =
      source.substringAfter("private fun completeInstallation(").substringBefore("fun teardown")
    assertTrue(
      "installation completion must drain every queued callback",
      completion.contains("installationCallbacks.toList()") &&
        completion.contains("installationCallbacks.clear()") &&
        completion.contains("callback(installed)"),
    )
    assertTrue(
      "stale installation generations must not attach and must finish teardown",
      ensureInstalled.contains("if (generation != installationGeneration) {") &&
        ensureInstalled.contains("if (deactivationInFlight)") &&
        ensureInstalled.contains("uninstallExtension(context, extension)") &&
        ensureInstalled.contains("finishDeactivation(true)") &&
        ensureInstalled.contains("return@post"),
    )
  }

  @Test
  fun `port connections and port messages revalidate the sender and fail closed`() {
    val source = controllerSource()

    val onConnect =
      source
        .substringAfter("override fun onConnect(port: WebExtension.Port)")
        .substringBefore("private val portDelegate")
    assertTrue(
      "onConnect must reject disallowed senders and port overflow",
      onConnect.contains("!senderAllowed(port.sender)") &&
        onConnect.contains("AddonBridgeTimeoutPolicy.canAcceptConnection(connectedPorts.size)"),
    )
    assertTrue(
      "rejected ports must be disconnected before any delegate is attached",
      onConnect.indexOf("port.disconnect()") >= 0 &&
        onConnect.indexOf("port.disconnect()") <
          onConnect.indexOf("port.setDelegate(portDelegate)"),
    )

    val portDelegate =
      source
        .substringAfter("object : WebExtension.PortDelegate")
        .substringBefore("private companion object")
    val onPortMessage = portDelegate.substringAfter("onPortMessage").substringBefore("onDisconnect")
    assertTrue(
      "port messages must revalidate the sender and disconnect on failure",
      onPortMessage.contains("!senderAllowed(port.sender)") &&
        onPortMessage.contains("port.disconnect()"),
    )
    val onDisconnect = portDelegate.substringAfter("onDisconnect")
    assertTrue(
      "port disconnect must drop the port and complete its abandoned pending requests",
      onDisconnect.contains("connectedPorts.remove(port)") &&
        onDisconnect.contains("completePendingRequest"),
    )
  }
}
