# GeckoView navigation and process recovery

LastHavenPlus pins GeckoView `161.0.20261118180411` (see `gradle/libs.versions.toml`).

## Navigation lifecycle

Each app-requested top-level navigation receives a random local attempt ID and monotonic elapsed-time origin. Diagnostics record the ID, elapsed time and bounded event labels only; they do not record the requested URL or page content.

The controller tracks the requested URL and session callback generation because GeckoView 161's `ProgressDelegate.onPageStart` and `onPageStop` callbacks do not expose a navigation/request ID. A callback is accepted for the active attempt only after a URL on the approved first-party game/auth domain starts in the current session generation, allowing legitimate redirects between first-party subdomains. Late callbacks after timeout, cancellation or failure are ignored until a new explicit navigation begins.

Initial game navigation, explicit reloads and approved server changes have a 30-second navigation timeout. Addon-bridge preparation for explicit reloads has its own 30-second bound; if preparation does not complete, navigation proceeds without claiming that the bridge snapshot was refreshed. Duplicate reload requests are coalesced while preparation or navigation is active.

A navigation timeout is not treated as proof that the GeckoView session or content process is dead. The controller does not close or destroy a session on timeout. It ends the loading presentation and exposes the existing recoverable failure UI with an explicit Retry action. GeckoView load errors retain their separate coarse category and numeric code.

## Content-process termination

GeckoView 161 documents that both `GeckoSession.ContentDelegate.onCrash` and `onKill` mean the affected session is closed and unusable. Calling `GeckoSession.open(GeckoRuntime)` is supported for recovery, but the crashed session's in-memory state is not preserved; applications should reload the page or restore a saved session state.

LastHavenPlus responds to either callback once per failed session. It replaces the unusable session through the existing process-scoped `GeckoRuntimeProvider`, reuses the app-private GeckoView profile, reinstalls the addon bridge, and reloads the selected approved game endpoint. It never clears cookies, storage, cache or profile data as a recovery shortcut.

Automatic recovery is bounded to two attempts with delays of 1,000 ms and 2,500 ms. A successful navigation resets the counter. If recovery is exhausted or the recovered navigation fails, the existing Restore/Retry UI remains available for an explicit user action. A healthy session is not recreated solely because a navigation timed out.

## Privacy and validation limits

- Diagnostics contain attempt IDs, elapsed time, event labels, safe GeckoView error categories/codes and exception class names only.
- Full URLs, query strings, credentials, cookies, tokens, headers, request/response bodies and game/addon content are not recorded.
- Attempt-state, timeout, cancellation, stale-callback, retry and bounded-recovery policy tests run as JVM tests without GeckoView native libraries.
- The x86_64 UI smoke target does not validate real GeckoView rendering or gameplay. No physical-device validation is claimed by this change.
