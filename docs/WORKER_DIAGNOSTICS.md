# Addon worker diagnostics

Issue #293 adds a read-only diagnostics view to **Settings → App diagnostics** in debug builds. It describes only workers intercepted by the launcher-owned addon bridge; it does not inspect arbitrary page workers or modify the hosted game.

## Data and lifecycle

The page-world worker overlay maintains a session-local registry with a hard cap of 512 intercepted workers. Each entry has a monotonic session-local ID, a sanitized name (ASCII letters, digits, dot, underscore and hyphen; at most 32 characters), a lifecycle state, and creation/last-change timestamps.

- **booting** — the intercepted worker was created but has not sent the bridge's ready signal.
- **ready** — the worker sent the bridge's ready signal.
- **failed** — boot timed out, the worker sent the bridge failure signal, or its error handler ran.
- **terminated** — the page explicitly terminated a worker that was still booting or ready.

The cumulative booted, failed and terminated totals are scoped to the current page/overlay session. A worker is removed from the live registry when it is torn down; historical rows are not retained.

## Reported fields

- Live worker count and the 512-worker cap.
- Lifecycle totals (booted, failed, terminated).
- Current and peak addon file-request pressure, alongside configured in-flight and pending limits.
- Addon mask sharing mode, current and maximum mask size, boots served, fallback copies and aggregate allocated bytes.
- `navigator.hardwareConcurrency`, when it is a sane integer hint.
- Per-live-worker ID, sanitized name, state, age and time since last state change.
- Snapshot capture time.

**Emscripten pthread-pool occupancy is always reported as unknown.** A live JavaScript `Worker` is not proof that a pthread is currently executing, idle, or waiting in an Emscripten pool. The diagnostics intentionally do not infer occupancy from worker count.

## Transport and privacy

The native app requests a snapshot only while the diagnostics view is composed. The request travels over the existing extension port to the last allowed game tab; the isolated-world bridge reads the page-world overlay snapshot and reconstructs it from a strict field allowlist before returning it. The Kotlin parser independently bounds counts, timestamps, names, states and list length.

The snapshot contains no worker URLs, page URLs, request URLs, query strings, addon file paths, request payloads or addon contents. It exposes no worker terminate/restart controls. A missing overlay, malformed response, disconnected bridge or timeout is represented as unavailable rather than treated as zero measured activity.

## Refresh and limitations

- Debug builds only (`FLAG_DEBUGGABLE`); release builds do not render this section.
- The view refreshes on entry and every five seconds while the view is visible and the activity is started. Refresh can also be requested manually.
- The view is read-only and does not reload, navigate, pause or otherwise control the GeckoView game session.
- Clearing local diagnostic logs is a separate action and requires explicit confirmation; canceling or dismissing that dialog leaves the existing logs unchanged.
- Values are local runtime diagnostics, not a performance benchmark or a complete view of every browser worker.
- Automated JavaScript and JVM tests cover the overlay lifecycle, bridge allowlist/relay, malformed data handling and parser bounds. Compose UI smoke tests cover loading, available, empty and unavailable states, manual refresh, and polling cancellation when the section is hidden or the activity is backgrounded. CI validates build and tests; physical-device rendering and behavior still require device testing.
