package com.neonyne.lasthavenlauncher

/**
 * Composition-owned session boundary. The host tracks object identity rather than equality so a
 * launcher-surface navigation cannot accidentally replace or close a still-live session.
 *
 * The generic type keeps this lifecycle seam usable with a fake session in JVM tests; production
 * supplies GeckoSession and its close operation without initializing GeckoView in the test JVM.
 */
internal interface SessionLifecycleHost<T : Any> {
  val currentSession: T?

  fun updateSession(session: T?)

  fun dispose()
}

internal class CompositionSessionLifecycleHost<T : Any>(
  private val closeSession: (T) -> Unit,
) : SessionLifecycleHost<T> {
  override var currentSession: T? = null
    private set

  private var disposed = false

  override fun updateSession(session: T?) {
    check(!disposed) { "Session lifecycle host is already disposed" }
    if (currentSession === session) return
    currentSession?.let(closeSession)
    currentSession = session
  }

  override fun dispose() {
    if (disposed) return
    disposed = true
    currentSession?.let(closeSession)
    currentSession = null
  }
}
