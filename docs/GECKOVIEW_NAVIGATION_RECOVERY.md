# GeckoView navigation and process recovery

LastHavenPlus pins GeckoView `161.0.20261118180411` (see `gradle/libs.versions.toml`).

## Navigation lifecycle

Each app-requested top-level navigation receives a random local attempt ID and monotonic elapsed-time origin. Diagnostics record the ID, elapsed time and bounded event labels only; they do not record the requested URL or page content.

**Navigation is unrestricted at the application layer.** LastHavenPlus does not filter destinations by scheme, host, port or URL syntax. GeckoView and Android handle destinations and schemes they support, including HTTP, HTTPS, JavaScript URLs, local/data URLs and custom schemes. A scheme that the platform cannot handle may still fail through GeckoView or Android; unrestricted application policy cannot make an unsupported scheme work. Android cleartext traffic is enabled so HTTP destinations are not blocked by the app's network security setting.

GeckoView 161's `ProgressDelegate.onPageStart` and `onPageStop` callbacks do not expose a navigation/request ID. Because destinations are unrestricted, the controller correlates a page start with the active attempt using the current session generation and attempt state, without applying an origin or redirect allowlist. This means progress callbacks alone cannot distinguish every late same-session callback from a redirect to another origin. Late callbacks after cancellation or failure are ignored until a new explicit navigation begins.

Initial game navigation, explicit reloads and server changes have no fixed wall-clock deadline. The loading presentation remains active until GeckoView reports a successful or failed page stop, a load error arrives, the request itself fails, the user cancels/retries, or the content process terminates. This avoids treating slow but active loads as failures after 30 seconds. Addon-bridge preparation for explicit reloads retains a separate 30-second bound; if preparation does not complete, navigation proceeds without claiming that the bridge snapshot was refreshed. Duplicate reload requests are coalesced while preparation or navigation is active.

A slow navigation is not treated as proof that the GeckoView session or content process is dead. GeckoView load errors retain their separate coarse category and numeric code; failed page stops and request exceptions expose the existing recoverable failure UI with an explicit Retry action.

## Security and platform behavior

- HTTP traffic is unencrypted and can be intercepted or modified on the network.
- JavaScript URLs execute in the context of the currently loaded page when GeckoView supports them.
- File/data/custom schemes may expose local content or invoke platform handling, depending on GeckoView and Android behavior.
- Allowing a URL at the application layer does not guarantee GeckoView or Android supports that scheme.
- The unrestricted navigation decision does not change addon bridge origin rules, addon ZIP import validation, updater verification, package installation safeguards or secret-handling rules.
- Diagnostics do not record full URLs, query strings, credentials, cookies, tokens, headers, request/response bodies or game/addon content.

## Content-process termination

GeckoView 161 documents that both `GeckoSession.ContentDelegate.onCrash` and `onKill` mean the affected session is closed and unusable. Calling `GeckoSession.open(GeckoRuntime)` is supported for recovery, but the crashed session's in-memory state is not preserved; applications should reload the page or restore a saved session state.

LastHavenPlus responds to either callback once per failed session. It replaces the unusable session through the existing process-scoped `GeckoRuntimeProvider`, reuses the app-private GeckoView profile, reinstalls the addon bridge, and reloads the selected game endpoint. It never clears cookies, storage, cache or profile data as a recovery shortcut.

Automatic recovery is bounded to two attempts with delays of 1,000 ms and 2,500 ms. A successful navigation resets the counter. If recovery is exhausted or the recovered navigation fails, the existing Restore/Retry UI remains available for an explicit user action. A healthy session is not recreated solely because a navigation is slow.

In the App diagnostics screen, enabling "Group attempts" renders the log grouped per attempt: each
`Navigation <id> +Xms` line is attached only to the identifier on its own line, so the full sequence
of a failed attempt (page start, failure, reload and automatic recovery attempts) can be inspected
in order with a bounded elapsed range per group. See DIAGNOSTIC_LOGS.md for the timeline filters,
search and copy scope.

## Validation limits

- Diagnostics contain attempt IDs, elapsed time, event labels, safe GeckoView error categories/codes and exception class names only. Uncaught page JavaScript errors add an allowlisted error kind plus at most four sanitized stack frames; each frame is only a validated script basename (`main.js`, `game.js`, `index.js`) or `unknown` with positive line/column numbers. Exception messages, function names, full paths, URLs, query strings, arguments and page/addon content are never recorded, and the schema is revalidated at the extension background and native boundaries.
- Attempt-state, long-running navigation, cancellation, stale-callback, retry and bounded-recovery policy tests run as JVM tests without GeckoView native libraries.
- The x86_64 UI smoke target does not validate real GeckoView rendering or gameplay. No physical-device validation is claimed by this change.
