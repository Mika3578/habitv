#!/usr/bin/env python3
"""Offline tests for validate_manifest_freshness.py."""

from __future__ import print_function

import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile


SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
VALIDATOR = os.path.join(SCRIPT_DIR, "validate_manifest_freshness.py")

sys.path.insert(0, SCRIPT_DIR)
from validate_manifest_freshness import (  # noqa: E402
    build_sort_key,
    newest_jar_in_directory,
    parse_manifest_line,
)


class ValidateManifestFreshnessTest(unittest.TestCase):
    def setUp(self):
        self.temp_dir = tempfile.mkdtemp(prefix="habitv-manifest-test-")

    def tearDown(self):
        shutil.rmtree(self.temp_dir, ignore_errors=True)

    def write_manifest(self, lines):
        manifest_path = os.path.join(
            self.temp_dir, "habitv-update-manifest.properties"
        )
        with open(manifest_path, "w", encoding="utf-8") as handle:
            handle.write("\n".join(lines) + "\n")

    def write_jar(self, relative_path):
        target_path = os.path.join(self.temp_dir, *relative_path.split("/"))
        os.makedirs(os.path.dirname(target_path), exist_ok=True)
        with open(target_path, "wb") as handle:
            handle.write(b"jar")

    def run_validator(self):
        completed = subprocess.run(
            [sys.executable, VALIDATOR, self.temp_dir],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )
        self.last_stderr = completed.stderr.decode("utf-8", errors="replace")
        return completed.returncode

    def test_manifest_coordinates_match_packaged_plugin(self):
        path = os.path.join(self.temp_dir, "sample.jar")
        for version in ("4.1.1", None):
            with zipfile.ZipFile(path, "w") as jar:
                jar.writestr(
                    "META-INF/maven/com.dabi.habitv/sample/pom.xml",
                    '<project xmlns="http://maven.apache.org/POM/4.0.0"><parent>'
                    '<groupId>com.dabi.habitv</groupId><version>4.3.0</version>'
                    '</parent><artifactId>sample</artifactId>'
                    + ("<version>4.1.1</version>" if version else "") + "</project>",
                )
            with open(path, "rb") as handle:
                digest = hashlib.sha256(handle.read()).hexdigest()
            fields = ["plugin", "com.dabi.habitv", "sample", version or "4.3.0",
                      "jar", "sample.jar", digest, "4.3"]
            self.write_manifest(["|".join(fields)])
            self.assertEqual(0, self.run_validator())
            for index, value in ((1, "other"), (3, "9.9.9"), (4, "zip")):
                with self.subTest(version=version, field=index):
                    changed = fields.copy()
                    changed[index] = value
                    self.write_manifest(["|".join(changed)])
                    self.assertNotEqual(0, self.run_validator())
                    self.assertIn("Unverified plugin", self.last_stderr)

    def write_plugin_manifest_line(self, version):
        relative = "sample-4.1.1.jar"
        path = os.path.join(self.temp_dir, relative)
        with zipfile.ZipFile(path, "w") as jar:
            jar.writestr(
                "META-INF/maven/com.dabi.habitv/sample/pom.xml",
                "<project><parent><groupId>com.dabi.habitv</groupId>"
                "<version>4.3.0-SNAPSHOT</version></parent><artifactId>sample</artifactId>"
                "<version>" + version + "</version></project>",
            )
        with open(path, "rb") as handle:
            digest = hashlib.sha256(handle.read()).hexdigest()
        return "plugin|com.dabi.habitv|sample|" + version + "|jar|" + relative + "|" + digest

    def test_check_framework_against_packaged_parent(self):
        line = self.write_plugin_manifest_line("4.1.1")
        for suffix in ("", "|4.1", "|4.4", "| 4.3"):
            with self.subTest(suffix=suffix):
                self.write_manifest([line + suffix])
                self.assertNotEqual(0, self.run_validator())
                self.assertIn("Framework line mismatch", self.last_stderr)
        prefix, digest = line.rsplit("|", 1)
        self.write_manifest([prefix + "|SHA256: " + digest.upper() + "|4.3"])
        self.assertEqual(0, self.run_validator())
        for suffix in ("", "|4.3"):
            self.write_manifest([line.replace("|sample|", "|other|") + suffix])
            self.assertNotEqual(0, self.run_validator())
            self.assertIn("Unverified plugin", self.last_stderr)
        same_line = self.write_plugin_manifest_line("4.3-SNAPSHOT")
        self.write_manifest([same_line])
        self.assertEqual(0, self.run_validator())
        self.write_manifest([same_line + "|"])
        self.assertNotEqual(0, self.run_validator())
        self.assertIn("Framework line mismatch", self.last_stderr)

    def test_accepts_newest_snapshot_jar(self):
        self.write_jar(
            "com/dabi/habitv/sample/4.1.0-SNAPSHOT/sample-4.1.0-20260519.221134-1.jar"
        )
        self.write_jar(
            "com/dabi/habitv/sample/4.1.0-SNAPSHOT/sample-4.1.0-20260530.144853-2.jar"
        )
        self.write_manifest(
            [
                "\ufeff# comment",
                "plugin|com.dabi.habitv|sample|4.1.0-SNAPSHOT|jar|"
                "com/dabi/habitv/sample/4.1.0-SNAPSHOT/"
                "sample-4.1.0-20260530.144853-2.jar|"
                + hashlib.sha256(b"jar").hexdigest(),
            ]
        )
        self.assertEqual(0, self.run_validator())

    def test_rejects_explicit_framework_without_descriptor(self):
        self.write_jar(
            "com/dabi/habitv/sample/4.1.0-SNAPSHOT/sample-4.1.0-20260530.144853-2.jar"
        )
        self.write_manifest(
            [
                "plugin|com.dabi.habitv|sample|4.1.0-SNAPSHOT|jar|"
                "com/dabi/habitv/sample/4.1.0-SNAPSHOT/"
                "sample-4.1.0-20260530.144853-2.jar|SHA256: "
                + hashlib.sha256(b"jar").hexdigest().upper() + "|4.3",
            ]
        )
        self.assertNotEqual(0, self.run_validator())
        self.assertIn("Unverified plugin", self.last_stderr)

    def test_rejects_missing_or_invalid_checksums_for_plugins_and_tools(self):
        for kind, extension in (("plugin", "jar"), ("tool", "zip")):
            path = "sample/latest/archive." + extension
            self.write_jar(path)
            for suffix in ("", "|", "|deadbeef", "|sha256:", "|" + "0" * 64):
                with self.subTest(kind=kind, suffix=suffix):
                    self.write_manifest([
                        f"{kind}|com.dabi.habitv|sample|latest|{extension}|{path}{suffix}"
                    ])
                    self.assertNotEqual(0, self.run_validator())
                    self.assertIn("SHA-256", self.last_stderr)

    def test_detects_tool_changed_after_manifest_generation(self):
        path = "tools/sample/latest/sample.zip"
        self.write_jar(path)
        self.write_manifest([
            "tool|com.dabi.habitv|sample|latest|zip|" + path
            + "|sha256:" + hashlib.sha256(b"jar").hexdigest()
        ])
        self.assertEqual(0, self.run_validator())
        with open(os.path.join(self.temp_dir, path), "ab") as handle:
            handle.write(b"changed")
        self.assertNotEqual(0, self.run_validator())
        self.assertIn("SHA-256 mismatch", self.last_stderr)

    def test_rejects_empty_manifest(self):
        self.write_manifest(["# no artifacts"])
        self.assertNotEqual(0, self.run_validator())
        self.assertIn("Manifest contains no artifacts", self.last_stderr)

    def test_rejects_invalid_artifact_paths(self):
        self.write_jar("tools/sample.zip")
        for path in ("../sample.zip", "tools/../sample.zip", "/sample.zip",
                     "D:/sample.zip", r"tools\sample.zip"):
            with self.subTest(path=path):
                self.write_manifest([
                    "tool|com.dabi.habitv|sample|latest|zip|" + path
                    + "|" + hashlib.sha256(b"jar").hexdigest()
                ])
                self.assertNotEqual(0, self.run_validator())
                self.assertIn("Invalid artifact path", self.last_stderr)

    def test_parse_manifest_line_keeps_checksum_separate(self):
        entry = parse_manifest_line(
            "plugin|com.dabi.habitv|sample|4.1.0-SNAPSHOT|jar|"
            "com/dabi/habitv/sample/4.1.0-SNAPSHOT/sample.jar|abc123"
        )
        self.assertIsNotNone(entry)
        self.assertEqual(
            entry["relativeUrl"],
            "com/dabi/habitv/sample/4.1.0-SNAPSHOT/sample.jar",
        )
        self.assertEqual(entry["checksum"], "abc123")

    def test_rejects_stale_snapshot_jar(self):
        self.write_jar(
            "com/dabi/habitv/sample/4.1.0-SNAPSHOT/sample-4.1.0-20260519.221134-1.jar"
        )
        self.write_jar(
            "com/dabi/habitv/sample/4.1.0-SNAPSHOT/sample-4.1.0-20260530.144853-2.jar"
        )
        self.write_manifest(
            [
                "plugin|com.dabi.habitv|sample|4.1.0-SNAPSHOT|jar|"
                "com/dabi/habitv/sample/4.1.0-SNAPSHOT/"
                "sample-4.1.0-20260519.221134-1.jar|"
                + hashlib.sha256(b"jar").hexdigest(),
            ]
        )
        self.assertNotEqual(0, self.run_validator())
        self.assertIn("Stale manifest entry", self.last_stderr)

    def test_rejects_missing_manifest_target(self):
        self.write_manifest(
            [
                "plugin|com.dabi.habitv|sample|4.1.0-SNAPSHOT|jar|"
                "com/dabi/habitv/sample/4.1.0-SNAPSHOT/missing.jar",
            ]
        )
        self.assertNotEqual(0, self.run_validator())
        self.assertIn("missing file", self.last_stderr)

    def test_rejects_missing_manifest_file(self):
        self.assertNotEqual(0, self.run_validator())
        self.assertIn("Missing manifest", self.last_stderr)

    def test_non_timestamped_snapshot_jar_sorts_below_timestamped(self):
        version_dir = os.path.join(
            self.temp_dir, "com", "dabi", "habitv", "sample", "4.1.0-SNAPSHOT"
        )
        os.makedirs(version_dir)
        plain = "sample-4.1.0-SNAPSHOT.jar"
        timestamped = "sample-4.1.0-20260530.144853-2.jar"
        for name in (plain, timestamped):
            with open(os.path.join(version_dir, name), "wb") as handle:
                handle.write(b"jar")

        self.assertLess(build_sort_key(plain), build_sort_key(timestamped))
        self.assertEqual(timestamped, newest_jar_in_directory(version_dir))

    def test_timestamp_tie_breaks_deterministically_on_filename(self):
        version_dir = os.path.join(
            self.temp_dir, "com", "dabi", "habitv", "sample", "4.1.0-SNAPSHOT"
        )
        os.makedirs(version_dir)
        plain = "sample-4.1.0-20260530.144853-2.jar"
        all_jar = "sample-4.1.0-20260530.144853-2-all.jar"
        for name in (plain, all_jar):
            with open(os.path.join(version_dir, name), "wb") as handle:
                handle.write(b"jar")

        self.assertGreater(build_sort_key(plain), build_sort_key(all_jar))
        self.assertEqual(plain, newest_jar_in_directory(version_dir))


if __name__ == "__main__":
    unittest.main()
