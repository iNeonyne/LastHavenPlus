#!/usr/bin/env python3
"""Fetch and verify a GitHub release by the exact ID returned by the release action."""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path
from typing import Any, Callable


def fetch_release_by_id(
    repository: str,
    release_id: str,
    run: Callable[..., Any] = subprocess.run,
) -> dict[str, Any]:
    if not isinstance(repository, str) or not re.fullmatch(
        r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository
    ):
        raise ValueError("repository must use owner/name form")
    if not isinstance(release_id, str) or not re.fullmatch(r"[1-9][0-9]*", release_id):
        raise ValueError("release ID must be a positive decimal integer")

    try:
        result = run(
            ["gh", "api", f"repos/{repository}/releases/{release_id}"],
            check=False,
            capture_output=True,
            text=True,
            timeout=30,
        )
    except subprocess.TimeoutExpired as error:
        raise ValueError("release-ID lookup timed out") from error

    if result.returncode != 0:
        raise ValueError("release-ID lookup failed")
    try:
        release = json.loads(result.stdout)
    except json.JSONDecodeError as error:
        raise ValueError("release-ID lookup returned malformed JSON") from error
    if not isinstance(release, dict):
        raise ValueError("release-ID lookup must return a JSON object")
    if type(release.get("id")) is not int or release["id"] != int(release_id):
        raise ValueError("release-ID lookup returned a different release")
    return release


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("repository")
    parser.add_argument("release_id")
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    try:
        release = fetch_release_by_id(args.repository, args.release_id)
        args.output.write_text(json.dumps(release), encoding="utf-8")
    except (OSError, ValueError) as error:
        print(f"release-ID verification failed: {error}", file=sys.stderr)
        return 1
    print(f"Fetched release {args.release_id} by ID.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
