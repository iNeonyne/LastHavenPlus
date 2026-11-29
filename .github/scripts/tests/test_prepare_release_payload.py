import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


SCRIPTS = Path(__file__).resolve().parents[1]
CERTIFICATE = "b3bbf7520e77dfc384a60b1eee6c5f205b978f9b453849e2be523f642018d263"


class PrepareReleasePayloadTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.scripts = self.root / ".github" / "scripts"
        self.scripts.mkdir(parents=True)
        shutil.copy(SCRIPTS / "prepare_release_payload.sh", self.scripts)
        shutil.copy(SCRIPTS / "bounded_release_input.py", self.scripts)

        self.apk = self.root / "app/build/outputs/apk/release/app-release.apk"
        self.apk.parent.mkdir(parents=True)
        self.target_bytes = b"target-apk-payload-" * 500
        self.apk.write_bytes(self.target_bytes)

        self.previous_apk = self.root / "previous.apk"
        self.previous_bytes = b"previous-apk-payload-" * 500
        self.previous_apk.write_bytes(self.previous_bytes)
        self.reconstructed_apk = self.root / "reconstructed.apk"
        self.reconstructed_apk.write_bytes(self.target_bytes)

        self.previous_manifest = self.root / "previous-manifest.json"
        self.write_previous_manifest()
        self.releases = self.root / "releases.json"
        self.write_releases()

        self.runner_temp = self.root / "runner-temp"
        self.runner_temp.mkdir()
        self.android_home = self.root / "android"
        signer = self.android_home / "build-tools/37.0.0/apksigner"
        signer.parent.mkdir(parents=True)
        signer.write_text(
            "#!/bin/sh\n"
            'printf "Signer #1 certificate SHA-256 digest: %s\\n" "$CERT_DIGEST"\n',
            encoding="utf-8",
        )
        signer.chmod(0o755)

        self.bin = self.root / "bin"
        self.bin.mkdir()
        self.write_command(
            "gh",
            '#!/bin/sh\n'
            'if [ "\${GH_FAIL:-0}" = "1" ]; then exit 1; fi\n'
            'if [ "\${GH_EMPTY:-0}" = "1" ]; then printf "[]"; else cat "$RELEASES_FIXTURE"; fi\n',
        )
        python_wrapper = (
            "#!/bin/bash\n"
            'if [[ "$1" == ".github/scripts/bounded_release_input.py" ]]; then\n'
            "  shift\n"
            '  if [[ "\${1:-}" == "--stdin" ]]; then\n'
            '    exec "$REAL_PYTHON" .github/scripts/bounded_release_input.py "$@"\n'
            "  fi\n"
            '  url="$1"\n'
            '  destination="$2"\n'
            '  if [[ "$url" == *"lasthavenplus-update.json" ]]; then\n'
            '    [[ "\${FAIL_MANIFEST_DOWNLOAD:-0}" != "1" ]] || exit 1\n'
            '    cp "$PREVIOUS_MANIFEST_FIXTURE" "$destination"\n'
            "  else\n"
            '    [[ "\${FAIL_APK_DOWNLOAD:-0}" != "1" ]] || exit 1\n'
            '    cp "$PREVIOUS_APK_FIXTURE" "$destination"\n'
            "  fi\n"
            "  exit 0\n"
            "fi\n"
            'exec "$REAL_PYTHON" "$@"\n'
        )
        self.write_command("python3", python_wrapper)
        self.write_command(
            "bsdiff",
            '#!/bin/sh\n'
            'if [ "\${DELTA_MODE:-success}" = "bsdiff_fail" ]; then exit 1; fi\n'
            'if [ "\${DELTA_MODE:-success}" = "large_patch" ]; then head -c 10000 /dev/zero > "$3"; '
            'else printf "tiny-patch" > "$3"; fi\n',
        )
        self.write_command(
            "bspatch",
            '#!/bin/sh\n'
            'if [ "\${DELTA_MODE:-success}" = "bspatch_fail" ]; then exit 1; fi\n'
            'cp "$RECONSTRUCTED_APK_FIXTURE" "$2"\n',
        )

        self.env = os.environ.copy()
        self.env.update(
            {
                "PATH": str(self.bin) + os.pathsep + os.environ["PATH"],
                "REAL_PYTHON": sys.executable,
                "RELEASE_VERSION": "2.2.0",
                "RELEASE_TAG": "v2.2.0",
                "RELEASE_VERSION_CODE": "2002000",
                "GITHUB_REPOSITORY": "owner/repo",
                "RUNNER_TEMP": str(self.runner_temp),
                "ANDROID_HOME": str(self.android_home),
                "RELEASES_FIXTURE": str(self.releases),
                "PREVIOUS_MANIFEST_FIXTURE": str(self.previous_manifest),
                "PREVIOUS_APK_FIXTURE": str(self.previous_apk),
                "RECONSTRUCTED_APK_FIXTURE": str(self.reconstructed_apk),
                "CERT_DIGEST": CERTIFICATE,
            }
        )

    def tearDown(self):
        self.temp.cleanup()

    def write_command(self, name, content):
        path = self.bin / name
        path.write_text(content, encoding="utf-8")
        path.chmod(0o755)

    def write_previous_manifest(self, digest=None):
        self.previous_manifest.write_text(
            json.dumps(
                {
                    "version": "2.1.0",
                    "versionCode": 2001000,
                    "apk": {
                        "name": "LastHavenPlus-2.1.0-stable-arm64-v8a.apk",
                        "size": len(self.previous_bytes),
                        "sha256": digest or hashlib.sha256(self.previous_bytes).hexdigest(),
                    },
                }
            ),
            encoding="utf-8",
        )

    def write_releases(self):
        self.releases.write_text(
            json.dumps(
                [
                    {
                        "draft": False,
                        "prerelease": False,
                        "tag_name": "v2.1.0",
                        "assets": [
                            {
                                "name": "lasthavenplus-update.json",
                                "browser_download_url": (
                                    "https://github.com/owner/repo/releases/download/"
                                    "v2.1.0/lasthavenplus-update.json"
                                ),
                            },
                            {
                                "name": "LastHavenPlus-2.1.0-stable-arm64-v8a.apk",
                                "browser_download_url": (
                                    "https://github.com/owner/repo/releases/download/"
                                    "v2.1.0/LastHavenPlus-2.1.0-stable-arm64-v8a.apk"
                                ),
                            },
                        ],
                    }
                ]
            ),
            encoding="utf-8",
        )

    def run_payload(self, **overrides):
        env = self.env.copy()
        env.update({key: str(value) for key, value in overrides.items()})
        result = subprocess.run(
            ["bash", ".github/scripts/prepare_release_payload.sh"],
            cwd=self.root,
            env=env,
            capture_output=True,
            text=True,
            timeout=180,
            check=False,
        )
        self.assertEqual(result.returncode, 0, result.stdout + "\n" + result.stderr)
        assets_dir = self.root / "release-assets"
        assets = sorted(path.name for path in assets_dir.iterdir())
        manifest = json.loads((assets_dir / "lasthavenplus-update.json").read_text())
        return result, assets, manifest

    def assert_full_apk_fallback(self, **overrides):
        _, assets, manifest = self.run_payload(**overrides)
        expected_apk = "LastHavenPlus-2.2.0-stable-arm64-v8a.apk"
        self.assertEqual([name for name in assets if name.endswith(".apk")], [expected_apk])
        self.assertIn("lasthavenplus-update.json", assets)
        self.assertFalse(any(name.endswith(".bsdiff") for name in assets))
        self.assertIsNone(manifest["patch"])
        self.assertEqual(manifest["apk"]["name"], expected_apk)
        self.assertEqual(manifest["apk"]["size"], len(self.target_bytes))
        self.assertEqual(manifest["apk"]["sha256"], hashlib.sha256(self.target_bytes).hexdigest())

    def test_api_lookup_failure_keeps_full_apk_and_manifest(self):
        self.assert_full_apk_fallback(GH_FAIL=1)

    def test_no_previous_stable_release_keeps_full_apk_and_manifest(self):
        self.assert_full_apk_fallback(GH_EMPTY=1)

    def test_bsdiff_failure_keeps_full_apk_and_manifest(self):
        self.assert_full_apk_fallback(DELTA_MODE="bsdiff_fail")

    def test_bspatch_failure_keeps_full_apk_and_manifest(self):
        self.assert_full_apk_fallback(DELTA_MODE="bspatch_fail")

    def test_large_patch_keeps_full_apk_and_manifest(self):
        self.assert_full_apk_fallback(DELTA_MODE="large_patch")

    def test_previous_apk_digest_mismatch_keeps_full_apk_and_manifest(self):
        self.write_previous_manifest(digest="0" * 64)
        self.assert_full_apk_fallback()

    def test_previous_signing_certificate_mismatch_keeps_full_apk_and_manifest(self):
        self.assert_full_apk_fallback(CERT_DIGEST="0" * 64)

    def test_previous_manifest_download_failure_keeps_full_apk_and_manifest(self):
        self.assert_full_apk_fallback(FAIL_MANIFEST_DOWNLOAD=1)

    def test_previous_apk_download_failure_keeps_full_apk_and_manifest(self):
        self.assert_full_apk_fallback(FAIL_APK_DOWNLOAD=1)

    def test_verified_smaller_patch_is_published_with_full_apk(self):
        _, assets, manifest = self.run_payload()
        patch_name = "lasthavenplus-arm64-v2.1.0-to-v2.2.0.bsdiff"
        self.assertIn("LastHavenPlus-2.2.0-stable-arm64-v8a.apk", assets)
        self.assertIn("lasthavenplus-update.json", assets)
        self.assertIn(patch_name, assets)
        self.assertEqual(manifest["patch"]["name"], patch_name)
        self.assertEqual(manifest["patch"]["fromVersion"], "2.1.0")
        self.assertEqual(manifest["patch"]["fromVersionCode"], 2001000)
        self.assertEqual(manifest["patch"]["fromSha256"], hashlib.sha256(self.previous_bytes).hexdigest())
        self.assertEqual(manifest["patch"]["sha256"], hashlib.sha256(b"tiny-patch").hexdigest())
        self.assertEqual(manifest["apk"]["sha256"], hashlib.sha256(self.target_bytes).hexdigest())


if __name__ == "__main__":
    unittest.main()
