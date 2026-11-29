# Automatic stable releases

Stable releases are produced from merges into `main`. The Android workflow calculates
the next SemVer version from tags that are reachable from the exact main commit, creates
the tag on that commit, builds and signs the ARM64 APK, verifies tests/signature/ABI,
generates the updater payload, and creates a **draft** GitHub Release only after every
required build and asset check succeeds.

## Release version rules

Use a Conventional Commit title for release-bearing changes:

- `feat: ...` or `feat(scope): ...` increments the minor version.
- `fix: ...`, `perf: ...`, `refactor: ...`, `revert: ...`, or `security: ...`
  increments the patch version.
- Add `!` before the colon (for example `feat(api)!: ...`) or include a
  `BREAKING CHANGE:` footer to increment the major version.
- `docs:`, `chore:`, `ci:`, `test:`, and `style:` commits do not create a
  release; they still run the normal main-branch CI build.

The next version is based on the highest valid `vMAJOR.MINOR.PATCH` tag reachable
from the current main commit. Beta-only tags are excluded unless their commits are
actually part of main history. This also lets a later main merge build on a previous
main draft release, even before that draft is published.

An explicit `[release:X.Y.Z]` marker and the manual `workflow_dispatch` version input
remain available for controlled promotions. The workflow rejects version regressions
and never rewrites a published release.

## Publication

The workflow always waits for the signed ARM64 build, unit tests, signing-certificate
and ABI verification, updater-payload generation, and final asset checks. By default it
creates a draft release. A main-branch merge commit containing the explicit
`[publish]` marker publishes the release only after every required check succeeds.
For a normal draft, remove the marker and publish from GitHub after review.

Release notes are taken from `.github/release/NOTES.md` and should match the version
entry in `CHANGELOG.md`. Update `.github/release/VERSION` to the version being
promoted. The release includes the verified ARM64 APK, updater manifest, and an optional
differential patch when its integrity and size checks pass.

### Versioned APK asset names

Stable releases publish the primary APK as
`LastHavenPlus-<version>-stable-arm64-v8a.apk` and retain an identical
`lasthavenplus-arm64.apk` compatibility alias. The update manifest deliberately
keeps `apk.name` set to the legacy alias for v2.5.0 clients and adds
`apk.versionedName` for newer clients. New updater builds prefer the validated
versioned name; older clients ignore that additional field and continue to
download the alias. This allows v2.5.0 clients to update without a manual install.
The workflow verifies that both APK assets have identical SHA-256 and size and
that both manifest names match the expected files. Delta generation prefers
`apk.versionedName` and falls back to the legacy `apk.name` for older releases.
Retain the alias until the compatibility window ends.
