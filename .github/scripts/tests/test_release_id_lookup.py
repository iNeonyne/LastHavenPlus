import json
import subprocess
import sys
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from fetch_release_by_id import fetch_release_by_id


class ReleaseIdLookupTests(unittest.TestCase):
    def test_fetches_exact_release_id_endpoint_and_checks_returned_id(self):
        runner = Mock(
            return_value=SimpleNamespace(
                returncode=0,
                stdout=json.dumps({"id": 12345, "tag_name": "v2.2.0"}),
            )
        )
        release = fetch_release_by_id("owner/repo", "12345", run=runner)
        self.assertEqual(release["tag_name"], "v2.2.0")
        runner.assert_called_once_with(
            ["gh", "api", "repos/owner/repo/releases/12345"],
            check=False,
            capture_output=True,
            text=True,
            timeout=30,
        )

    def test_rejects_non_positive_or_non_decimal_release_ids_before_lookup(self):
        runner = Mock()
        for value in ("", "0", "-1", "1.5", "1/../../tags/v1"):
            with self.subTest(value=value):
                with self.assertRaisesRegex(ValueError, "positive decimal"):
                    fetch_release_by_id("owner/repo", value, run=runner)
        runner.assert_not_called()

    def test_rejects_invalid_repository_before_lookup(self):
        runner = Mock()
        with self.assertRaisesRegex(ValueError, "owner/name"):
            fetch_release_by_id("https://github.com/owner/repo", "123", run=runner)
        runner.assert_not_called()

    def test_rejects_lookup_failure(self):
        runner = Mock(return_value=SimpleNamespace(returncode=1, stdout=""))
        with self.assertRaisesRegex(ValueError, "lookup failed"):
            fetch_release_by_id("owner/repo", "123", run=runner)

    def test_rejects_malformed_or_non_object_response(self):
        for stdout in ("{", "[]", "null", '"release"'):
            with self.subTest(stdout=stdout):
                runner = Mock(return_value=SimpleNamespace(returncode=0, stdout=stdout))
                with self.assertRaises(ValueError):
                    fetch_release_by_id("owner/repo", "123", run=runner)

    def test_rejects_response_for_a_different_release_id(self):
        runner = Mock(
            return_value=SimpleNamespace(
                returncode=0,
                stdout=json.dumps({"id": 456, "tag_name": "v2.2.0"}),
            )
        )
        with self.assertRaisesRegex(ValueError, "different release"):
            fetch_release_by_id("owner/repo", "123", run=runner)

    def test_rejects_non_integer_response_id(self):
        runner = Mock(
            return_value=SimpleNamespace(
                returncode=0,
                stdout=json.dumps({"id": "123"}),
            )
        )
        with self.assertRaisesRegex(ValueError, "different release"):
            fetch_release_by_id("owner/repo", "123", run=runner)

    def test_rejects_lookup_timeout(self):
        runner = Mock(side_effect=subprocess.TimeoutExpired("gh", 30))
        with self.assertRaisesRegex(ValueError, "timed out"):
            fetch_release_by_id("owner/repo", "123", run=runner)


if __name__ == "__main__":
    unittest.main()
