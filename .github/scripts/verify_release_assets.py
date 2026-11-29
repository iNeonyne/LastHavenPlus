#!/usr/bin/env python3
"""Validate the single versioned APK and update manifest release assets."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from pathlib import Path
from typing import Any

CANONICAL_MANIFEST = "lasthavenplus-update.json"
LEGACY_ASSETS = {
    "lasthavenplus-arm64.apk",
    "lasthavenlauncher-arm64.apk",
    "lasthavenlauncher-update.json",
}


def validate_release_assets(
    release: dict[str, Any], expected_tag: str, manifest_bytes: bytes
) -> None:
    if not isinstance(release, dict):
        raise ValueError("release metadata must be a JSON object")
    if not isinstance(expected_tag, str) or not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", expected_tag):
        raise ValueError("release tag must use vMAJOR.MINOR.PATCH")
    if release.get("tag_name") != expected_tag:
        raise ValueError(f"release tag must be {expected_tag}")
    version = expected_tag[1:]
    expected_apk = f"LastHavenPlus-{version}-stable-arm64-v8a.apk"

    assets = release.get("assets")
    if not isinstance(assets, list):
        raise ValueError("release assets must be a list")

    names = []
    assets_by_name = {}
    for asset in assets:
        if not isinstance(asset, dict) or not isinstance(asset.get("name"), str):
            raise ValueError("every release asset must have a string name")
        names.append(asset["name"])
        assets_by_name[asset["name"]] = asset

    apk_names = [name for name in names if name.lower().endswith(".apk")]
    if apk_names != [expected_apk]:
        raise ValueError(
            "release must contain exactly one versioned APK named "
            f"{expected_apk}; found {apk_names}"
        )

    apk_size = assets_by_name[expected_apk].get("size")
    if type(apk_size) is not int or apk_size <= 0:
        raise ValueError("versioned APK size must be a positive integer")

    if names.count(CANONICAL_MANIFEST) != 1:
        raise ValueError(f"release must contain exactly one {CANONICAL_MANIFEST}")
    manifest_digest = hashlib.sha256(manifest_bytes).hexdigest()
    if assets_by_name[CANONICAL_MANIFEST].get("digest") != f"sha256:{manifest_digest}":
        raise ValueError("published update manifest digest does not match the staged manifest")

    manifest = json.loads(manifest_bytes)
    if not isinstance(manifest, dict) or manifest.get("version") != version:
        raise ValueError("update manifest version must match the release tag")
    apk = manifest.get("apk")
    if not isinstance(apk, dict) or apk.get("name") != expected_apk:
        raise ValueError(f"update manifest must reference {expected_apk}")
    if type(apk.get("size")) is not int or apk["size"] != apk_size:
        raise ValueError("update manifest APK size must match the published APK")
    sha256 = apk.get("sha256")
    if not isinstance(sha256, str) or not re.fullmatch(r"[0-9a-f]{64}", sha256):
        raise ValueError("update manifest APK SHA-256 is invalid")
    if assets_by_name[expected_apk].get("digest") != f"sha256:{sha256}":
        raise ValueError("versioned APK digest must match the update manifest")

    legacy = sorted(LEGACY_ASSETS.intersection(names))
    if legacy:
        raise ValueError(f"obsolete or duplicate release assets must be absent: {legacy}")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("release_json", type=Path)
    parser.add_argument("expected_tag")
    parser.add_argument("staged_manifest", type=Path)
    args = parser.parse_args()

    try:
        with args.release_json.open(encoding="utf-8") as source:
            release = json.load(source)
        validate_release_assets(release, args.expected_tag, args.staged_manifest.read_bytes())
    except (OSError, ValueError) as error:
        print(f"release asset validation failed: {error}", file=sys.stderr)
        return 1

    print(f"Verified {args.expected_tag}: exactly one versioned APK and one update manifest.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
