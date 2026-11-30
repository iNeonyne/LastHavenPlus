# LastHavenPlus v2.6.1 — Worker compatibility hotfix

This hotfix improves compatibility with addon pthread workers and makes GeckoView load failures easier to diagnose.

## Fixes

- **Addon worker compatibility:** Raise the intercepted pthread Worker-object ceiling to 512 while retaining on-demand creation. This is a hard interception ceiling, not a preallocated pool size or a guarantee that 512 simultaneous pthreads are safe on every device.
- **XPI compatibility:** Preserve the broader pthread worker matching and validated multi-URL interception behavior introduced in v2.6.0.
- **Load-error diagnostics:** Show a safe GeckoView load-error category and numeric error code when a game page fails to load. Sensitive load-error URLs and certificate details are not surfaced or logged.

## Compatibility

- Android 10 (API 29) or newer.
- ARM64 devices only (`arm64-v8a`).
- Mozilla GeckoView 161.
- Existing application ID and established release-signing identity are preserved.

## Validation and limitations

- CI validates the Android build, lint/format checks, unit tests, worker interception regression tests and independent unsigned APK reproducibility.
- The worker ceiling is a safety bound, not a recommendation to run hundreds of pthreads concurrently.
- Physical-device gameplay, high-worker-count memory behavior and real update installation are not claimed as tested by CI alone.
