# App diagnostic logs

LastHavenPlus stores a bounded diagnostic log locally to help explain startup, navigation, browser and update failures. It is not analytics or a remote telemetry service.

## What's recorded

Entries include a timestamp, severity (Info, Warning or Error), component tag and a short diagnostic message. The current log covers:

- Application and Activity lifecycle transitions, app version and Android API level.
- Startup attempts, page-load completion/failure, navigation timeouts and recovery events, using a per-startup correlation identifier and elapsed time where available.
- GeckoView runtime setup and session lifecycle.
- Uncaught page JavaScript errors, as an allowlisted error kind plus at most four sanitized stack frames. Each frame is only a validated script basename (`main.js`, `game.js`, `index.js`) or `unknown`, with positive line/column numbers. Exception messages, function names, full paths, URLs, query strings, arguments and page/addon content are never recorded. Stacks that cannot be read (missing or cross-realm) fall back to the existing coarse `uncaught <kind> <source> <line>:<column>` entry.
- Addon bridge installation and bridge failure events. The live worker snapshot is displayed separately in debug builds.
- Update checks, download/verification outcomes and Android installer handoff failures.

Messages use explicit state or failure categories. Arbitrary hosted-page content, page URLs, request URLs, addon source code, request payloads and user-entered game content are not collected. Page error entries are validated against the same strict allowlist schema at the extension background and native boundaries; malformed, oversized or unexpected fields are dropped.

## Live diagnostics screen

The App diagnostics screen shows the recent log in a fixed-height 240dp panel. The log scrolls independently; it does not make the entire Settings/Diagnostics page grow with every new entry. While the diagnostics screen is visible and the Activity is started, the viewer refreshes every three seconds. The header shows the number of entries, warnings and errors, plus the time of the last successful refresh. Manual refresh and clear remain available.

The separate worker diagnostics section is read-only and debug-build-only. It reports only the allowlisted worker snapshot described in WORKER_DIAGNOSTICS.md.

## Timeline view, filters and copy

When the log has loaded, the viewer additionally renders it as a correlated timeline. Entries are
parsed from the persisted, already-sanitized log text; no log emission format changed. Correlation
reuses the identifiers already embedded in each line: `Startup <uuid> +Xms | …` marks the local
debug session and `Navigation <uuid> +Xms | …` marks one navigation attempt. Each entry is grouped
strictly by the identifier on its own line, so a stale or reordered line can never be attached to a
newer attempt. Lines that do not match the log format (for example legacy rotated content) are kept
and shown under an explicit "Uncorrelated events" bucket with an unknown severity, and entries
without a correlation token are represented explicitly instead of being guessed.

Above the log panel you can:

- Filter by severity (all, info, warnings, errors) and by component tag.
- Search the log with free text; matching covers the sanitized detail, component and correlation
  fields only — never raw, unsanitized content.
- Toggle "Group attempts" to show correlated entries grouped per attempt id (displayed as a short
  prefix) with an elapsed range, plus the trailing uncorrelated bucket.
- See a concise failure summary of the parsed log: navigation failures, GeckoView automatic
  recovery attempts, JavaScript errors and bridge failures.

Rendering is bounded to the most recent 400 entries of the filtered result; the full sanitized text
remains available through Share. "Copy logs" copies the selected scope to the system clipboard:
the whole sanitized log content when no filter or search is active, otherwise the filtered entries
in the same rendered form shown on screen. A non-blocking status line reports success, an empty
scope or a clipboard failure. Refresh, auto-refresh, clear (with its confirmation dialog) and share
behavior are unchanged, and all privacy boundaries above still apply.

## Storage, retention and privacy

- The log is held in the app-private filesDir/diagnostics directory and is not uploaded.
- The active file is limited to 512 KiB; the previous file is retained as a single rotated generation.
- The viewer reads a bounded tail of up to 80,000 characters.
- URLs are redacted. Authorization and cookie headers, bearer credentials, tokens, passwords, session identifiers, secrets and API keys are redacted before entries are written and before they are exported.
- Sharing is initiated explicitly by the user from the diagnostics screen. Review the content before sending it. Connection-check results are included only when the user selects the corresponding checkbox.
- Clear removes the local log and temporary diagnostic exports.

## Writer and operation ordering

Log appends are submitted to a dedicated single-thread writer. Submission is non-blocking for
GeckoView callbacks and lifecycle callers, and FIFO execution preserves the order in which writes
are accepted. Reads, clear operations and share/export generation are submitted to the same writer
and wait for their operation to finish, so they observe all earlier accepted writes and cannot race
a partially written entry. Temporary export cleanup also runs on this writer.

The writer is process-scoped and daemon-backed; ordinary Activity pause, stop and destruction do
not shut it down. An internal flush barrier waits for all previously accepted writer tasks. Only
abrupt process termination can interrupt the final queued writes. Diagnostic I/O and queue
submission failures are non-fatal and must not interrupt gameplay or app lifecycle.

The log is intended to explain what the launcher did and when. It is not a complete GeckoView trace, a performance benchmark, or a record of every event on the hosted game page. The launcher does not change the hosted game website or its content.
