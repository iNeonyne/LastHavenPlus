import hashlib
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from verify_release_assets import validate_release_assets


class ReleaseAssetValidationTests(unittest.TestCase):
    def setUp(self):
        self.manifest = {
            "version": "2.2.0",
            "apk": {
                "name": "lasthavenplus-arm64.apk",
                "versionedName": "LastHavenPlus-2.2.0-stable-arm64-v8a.apk",
                "size": 100,
                "sha256": "a" * 64,
            },
        }

    def manifest_bytes(self):
        return json.dumps(self.manifest).encode()

    def validate(self, release, tag):
        validate_release_assets(release, tag, self.manifest_bytes())

    def valid_release(self):
        apk_digest = "sha256:" + "a" * 64
        manifest_digest = "sha256:" + hashlib.sha256(self.manifest_bytes()).hexdigest()
        return {
            "tag_name": "v2.2.0",
            "assets": [
                {"name": "LastHavenPlus-2.2.0-stable-arm64-v8a.apk", "size": 100, "digest": apk_digest},
                {"name": "lasthavenplus-arm64.apk", "size": 100, "digest": apk_digest},
                {"name": "lasthavenplus-update.json", "size": 200, "digest": manifest_digest},
            ],
        }

    def test_accepts_versioned_release_assets_and_compatibility_alias(self):
        self.validate(self.valid_release(), "v2.2.0")

    def test_rejects_wrong_tag(self):
        with self.assertRaisesRegex(ValueError, "release tag"):
            self.validate(self.valid_release(), "v2.3.0")

    def test_rejects_missing_apk(self):
        release = self.valid_release()
        release["assets"] = [release["assets"][2]]
        with self.assertRaisesRegex(ValueError, "exactly one versioned APK"):
            self.validate(release, "v2.2.0")

    def test_rejects_missing_compatibility_alias(self):
        release = self.valid_release()
        release["assets"].pop(1)
        with self.assertRaisesRegex(ValueError, "exactly one versioned APK"):
            self.validate(release, "v2.2.0")

    def test_rejects_multiple_apks(self):
        release = self.valid_release()
        release["assets"].append({"name": "unexpected.apk", "size": 100})
        with self.assertRaisesRegex(ValueError, "exactly one versioned APK"):
            self.validate(release, "v2.2.0")

    def test_rejects_noncanonical_apk(self):
        release = self.valid_release()
        release["assets"][0]["name"] = "LastHavenPlus-2.1.0-stable-arm64-v8a.apk"
        with self.assertRaisesRegex(ValueError, "exactly one versioned APK"):
            self.validate(release, "v2.2.0")

    def test_rejects_unversioned_or_mismatched_release_tag(self):
        release = self.valid_release()
        release["assets"][0]["name"] = "lasthavenplus-unversioned.apk"
        with self.assertRaisesRegex(ValueError, "exactly one versioned APK"):
            self.validate(release, "v2.2.0")
        with self.assertRaisesRegex(ValueError, "vMAJOR.MINOR.PATCH"):
            self.validate(release, "latest")

    def test_rejects_missing_or_duplicate_manifest(self):
        release = self.valid_release()
        release["assets"] = release["assets"][:2]
        with self.assertRaisesRegex(ValueError, "exactly one"):
            self.validate(release, "v2.2.0")
        release = self.valid_release()
        release["assets"].append({"name": "lasthavenplus-update.json", "size": 200})
        with self.assertRaisesRegex(ValueError, "exactly one"):
            self.validate(release, "v2.2.0")

    def test_rejects_legacy_assets(self):
        release = self.valid_release()
        release["assets"].append({"name": "lasthavenlauncher-arm64.apk", "size": 100})
        with self.assertRaisesRegex(ValueError, "exactly one versioned APK"):
            self.validate(release, "v2.2.0")
        release = self.valid_release()
        release["assets"].append({"name": "lasthavenlauncher-update.json", "size": 200})
        with self.assertRaisesRegex(ValueError, "obsolete"):
            self.validate(release, "v2.2.0")

    def test_rejects_compatibility_alias_with_different_size(self):
        release = self.valid_release()
        release["assets"][1]["size"] = 99
        with self.assertRaisesRegex(ValueError, "alias size must match"):
            self.validate(release, "v2.2.0")

    def test_rejects_manifest_with_mismatched_version(self):
        self.manifest["version"] = "2.3.0"
        with self.assertRaisesRegex(ValueError, "manifest version"):
            self.validate(self.valid_release(), "v2.2.0")

    def test_rejects_manifest_with_mismatched_versioned_apk_name(self):
        self.manifest["apk"]["versionedName"] = "LastHavenPlus-2.1.0-stable-arm64-v8a.apk"
        with self.assertRaisesRegex(ValueError, "manifest must reference versioned APK"):
            self.validate(self.valid_release(), "v2.2.0")

    def test_rejects_manifest_without_legacy_updater_alias(self):
        self.manifest["apk"]["name"] = "LastHavenPlus-2.2.0-stable-arm64-v8a.apk"
        with self.assertRaisesRegex(ValueError, "legacy APK name"):
            self.validate(self.valid_release(), "v2.2.0")

    def test_rejects_manifest_with_mismatched_apk_size(self):
        self.manifest["apk"]["size"] = 99
        with self.assertRaisesRegex(ValueError, "manifest APK size"):
            self.validate(self.valid_release(), "v2.2.0")

    def test_rejects_uploaded_asset_digest_mismatches(self):
        for index, message in enumerate(("versioned APK digest", "alias digest", "manifest digest")):
            with self.subTest(asset=index):
                release = self.valid_release()
                release["assets"][index]["digest"] = "sha256:" + "b" * 64
                with self.assertRaisesRegex(ValueError, message):
                    self.validate(release, "v2.2.0")

    def test_rejects_malformed_asset_entries(self):
        release = self.valid_release()
        release["assets"].append("not-an-asset")
        with self.assertRaisesRegex(ValueError, "string name"):
            self.validate(release, "v2.2.0")


if __name__ == "__main__":
    unittest.main()
