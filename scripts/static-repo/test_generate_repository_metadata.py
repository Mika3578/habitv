#!/usr/bin/env python3
"""Offline tests for generate_repository_metadata.py SNAPSHOT jar selection."""

from __future__ import print_function

import hashlib
import os
import shutil
import sys
import tempfile
import unittest
import zipfile


SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, SCRIPT_DIR)

from generate_repository_metadata import build_manifest_lines, latest_jar  # noqa: E402
from validate_manifest_freshness import build_sort_key  # noqa: E402


class GenerateRepositoryMetadataSnapshotTest(unittest.TestCase):
    def setUp(self):
        self.temp_dir = tempfile.mkdtemp(prefix="habitv-metadata-test-")

    def tearDown(self):
        shutil.rmtree(self.temp_dir, ignore_errors=True)

    def write_jar(self, filename):
        path = os.path.join(self.temp_dir, filename)
        with open(path, "wb") as handle:
            handle.write(b"jar")

    def test_build_10_sorts_newer_than_build_9(self):
        build_9 = "sample-4.1.0-20260530.144853-9.jar"
        build_10 = "sample-4.1.0-20260530.144853-10.jar"
        self.assertLess(build_sort_key(build_9), build_sort_key(build_10))

        for name in (build_9, build_10):
            self.write_jar(name)
        self.assertEqual(build_10, latest_jar(self.temp_dir))

    def test_timestamped_outranks_plain_snapshot_jar(self):
        plain = "sample-4.1.0-SNAPSHOT.jar"
        timestamped = "sample-4.1.0-20260530.144853-2.jar"
        for name in (plain, timestamped):
            self.write_jar(name)
        self.assertEqual(timestamped, latest_jar(self.temp_dir))

    def test_plain_jar_outranks_all_jar_for_same_build(self):
        plain = "sample-4.1.0-20260530.144853-2.jar"
        all_jar = "sample-4.1.0-20260530.144853-2-all.jar"
        for name in (plain, all_jar):
            self.write_jar(name)
        self.assertEqual(plain, latest_jar(self.temp_dir))

    def test_ignores_sources_and_javadoc_jars(self):
        main_jar = "sample-4.1.0-20260530.144853-2.jar"
        for name in (
            main_jar,
            "sample-4.1.0-20260530.144853-2-sources.jar",
            "sample-4.1.0-20260530.144853-2-javadoc.jar",
        ):
            self.write_jar(name)
        self.assertEqual(main_jar, latest_jar(self.temp_dir))


class GenerateRepositoryMetadataChecksumTest(unittest.TestCase):
    def setUp(self):
        self.repo_root = tempfile.mkdtemp(prefix="habitv-manifest-test-")

    def tearDown(self):
        shutil.rmtree(self.repo_root, ignore_errors=True)

    def write_file(self, segments, content):
        path = os.path.join(self.repo_root, *segments)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as handle:
            handle.write(content)

    def test_manifest_prefers_numeric_patch_order(self):
        for version in ("4.2.9-SNAPSHOT", "4.2.10-SNAPSHOT"):
            self.write_file(["com", "dabi", "habitv", "sample", version,
                             "sample-{}.jar".format(version)], b"sample")
        rows = [line for line in build_manifest_lines(self.repo_root, ["sample"])
                if line.startswith("plugin|")]
        self.assertEqual(["4.2.10-SNAPSHOT"], [line.split("|")[3] for line in rows])

    def test_manifest_reports_framework_line_from_packaged_plugin(self):
        root = os.path.join(self.repo_root, "com", "dabi", "habitv", "sample", "4.1.0-SNAPSHOT")
        os.makedirs(root)
        with zipfile.ZipFile(os.path.join(root, "sample-4.1.0-SNAPSHOT.jar"), "w") as jar:
            jar.writestr("META-INF/maven/com.dabi.habitv/sample/pom.xml",
                         '<project xmlns="http://maven.apache.org/POM/4.0.0"><parent>'
                         '<groupId>com.dabi.habitv</groupId><artifactId>parent</artifactId>'
                         '<version>4.3.3-SNAPSHOT</version></parent></project>')
        entries = [line for line in build_manifest_lines(self.repo_root, ["sample"])
                   if line.startswith("plugin|")]
        self.assertEqual(1, len(entries))
        self.assertEqual("4.3", entries[0].split("|")[7])

    def test_manifest_lines_carry_sha256_of_artifact_bytes(self):
        jar_bytes = b"plugin jar bytes"
        zip_bytes = b"tool zip bytes"
        self.write_file(
            ["com", "dabi", "habitv", "sample", "4.1.0-SNAPSHOT",
             "sample-4.1.0-20260530.144853-2.jar"],
            jar_bytes,
        )
        self.write_file(["tools", "sampletool", "1.0", "sampletool.zip"], zip_bytes)

        lines = build_manifest_lines(self.repo_root, ["sample"])
        entries = [line for line in lines if not line.startswith("#")]

        self.assertEqual(
            [
                "plugin|com.dabi.habitv|sample|4.1.0-SNAPSHOT|jar|"
                "com/dabi/habitv/sample/4.1.0-SNAPSHOT/sample-4.1.0-20260530.144853-2.jar|"
                "sha256:" + hashlib.sha256(jar_bytes).hexdigest(),
                "tool|com.dabi.habitv|sampletool|1.0|zip|tools/sampletool/1.0/sampletool.zip|"
                "sha256:" + hashlib.sha256(zip_bytes).hexdigest(),
            ],
            entries,
        )

    def test_lone_backup_is_not_a_release(self):
        self.write_file(["tools", "example", "1.0", "0-backup.zip"], b"backup")
        with self.assertRaisesRegex(ValueError, "Unexpected archive name"):
            build_manifest_lines(self.repo_root, [])

    def test_ambiguous_tool_archives(self):
        self.write_file(["tools", "example", "1.0", "example.zip"], b"release")
        self.write_file(["tools", "example", "1.0", "0-backup.zip"], b"backup")
        with self.assertRaisesRegex(ValueError, "Multiple tool archives"):
            build_manifest_lines(self.repo_root, [])


if __name__ == "__main__":
    unittest.main()
