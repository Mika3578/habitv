#!/usr/bin/env python3
"""Check staged artifact digests and SNAPSHOT JAR freshness."""

from __future__ import print_function

import argparse
import hashlib
import os
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET
import zipfile


BUILD_ID_PATTERN = re.compile(r"-(\d{8}\.\d{6}-\d+)(?:-all)?\.jar$")
OBSOLETE_HOST_PATTERN = re.compile(r"dabiboo|free\.fr", re.IGNORECASE)
VALID_ENTRY_TYPES = frozenset(["plugin", "tool"])


def fail(errors, message):
    errors.append(message)


def build_sort_key(filename):
    """Return a sortable key; timestamped Maven SNAPSHOT jars outrank plain *-SNAPSHOT.jar names."""
    match = BUILD_ID_PATTERN.search(filename)
    if not match:
        return (0, "", -1, -1, 0, filename)

    build_id = match.group(1)
    parts = build_id.split("-", 1)
    if len(parts) != 2:
        return (0, "", -1, -1, 0, filename)

    date_time, build_number = parts
    if "." not in date_time:
        return (0, "", -1, -1, 0, filename)

    date_part, time_part = date_time.split(".", 1)
    try:
        all_penalty = 1 if filename.endswith("-all.jar") else 0
        return (1, date_part, int(time_part), int(build_number), -all_penalty, filename)
    except ValueError:
        return (0, "", -1, -1, 0, filename)


def newest_jar_in_directory(version_dir):
    jars = []
    for name in os.listdir(version_dir):
        if not name.endswith(".jar"):
            continue
        if name.endswith("-sources.jar") or name.endswith("-javadoc.jar"):
            continue
        jars.append(name)
    if not jars:
        return None
    return max(jars, key=build_sort_key)


def framework_line(path, artifact_id, *, entry=None):
    pom = "META-INF/maven/com.dabi.habitv/{}/pom.xml".format(artifact_id)
    if not zipfile.is_zipfile(path):
        return None
    with zipfile.ZipFile(path) as jar:
        if pom not in jar.namelist():
            if entry is not None and any(re.fullmatch(
                    r"META-INF/maven/com[.]dabi[.]habitv/[^/]+/pom[.]xml", name
            ) for name in jar.namelist()):
                raise ValueError("Plugin descriptor does not match the manifest")
            return None
        project = ET.fromstring(jar.read(pom))
    parent = project.find("{*}parent")
    if entry is not None:
        # Maven inherits group and version independently from the parent.
        group = project.findtext("{*}groupId") or project.findtext("{*}parent/{*}groupId")
        version = project.findtext("{*}version") or project.findtext("{*}parent/{*}version")
        if (group != entry["groupId"] or group != "com.dabi.habitv"
                or project.findtext("{*}artifactId") != artifact_id
                or version != entry["version"] or entry["packaging"] != "jar"):
            raise ValueError("Plugin coordinates do not match the manifest")
    if parent is None or parent.findtext("{*}groupId") != "com.dabi.habitv":
        return None
    match = re.match(r"^(\d+\.\d+)\.", parent.findtext("{*}version") or "")
    return match.group(1) if match else None


def parse_manifest_line(line):
    """Parse fields before validating the file and its required checksum."""
    parts = line.split("|")
    if len(parts) < 6:
        return None
    if parts[0] not in VALID_ENTRY_TYPES:
        return None

    entry_type = parts[0]
    group_id = parts[1]
    artifact_id = parts[2]
    version = parts[3]
    packaging = parts[4]
    relative_url = parts[5]
    checksum = parts[6] if len(parts) > 6 else None

    return {
        "type": entry_type,
        "groupId": group_id,
        "artifactId": artifact_id,
        "version": version,
        "packaging": packaging,
        "relativeUrl": relative_url,
        "checksum": checksum,
        "frameworkLine": parts[7] if len(parts) > 7 else None,
    }


def parse_manifest(manifest_path, errors):
    entries = []
    if not os.path.isfile(manifest_path):
        fail(errors, "Missing manifest {}".format(manifest_path))
        return entries

    with open(manifest_path, "r", encoding="utf-8-sig") as handle:
        for line_number, raw_line in enumerate(handle, start=1):
            line = raw_line.strip()
            if not line or line.startswith("#"):
                continue
            if OBSOLETE_HOST_PATTERN.search(line):
                fail(
                    errors,
                    "Obsolete host reference in manifest line {}: {}".format(
                        line_number, line
                    ),
                )
                continue

            parsed = parse_manifest_line(line)
            if parsed is None:
                fail(
                    errors,
                    "Invalid manifest line {}: {}".format(line_number, line),
                )
                continue

            parsed["line"] = line_number
            entries.append(parsed)

    return entries


def check_checksum(path, entry, errors):
    expected = (entry["checksum"] or "").strip().lower()
    if expected.startswith("sha256:"):
        expected = expected[len("sha256:"):].strip()
    if not re.fullmatch("[0-9a-f]{64}", expected):
        fail(errors, "Missing or invalid SHA-256 on manifest line {}".format(entry["line"]))
        return

    digest = hashlib.sha256()
    try:
        with open(path, "rb") as handle:
            for block in iter(lambda: handle.read(65536), b""):
                digest.update(block)
    except OSError:
        fail(errors, "Unreadable artifact on manifest line {}".format(entry["line"]))
        return
    if digest.hexdigest() != expected:
        fail(errors, "SHA-256 mismatch on manifest line {}".format(entry["line"]))


def validate_manifest_entries(repository_root, entries, errors):
    if not entries:
        fail(errors, "Manifest contains no artifacts")
        return
    root = Path(repository_root).resolve()
    for entry in entries:
        relative_url = entry["relativeUrl"]
        if (relative_url.startswith("/") or ":" in relative_url
                or "\\" in relative_url or ".." in relative_url.split("/")):
            fail(errors, "Invalid artifact path on manifest line {}".format(entry["line"]))
            continue
        target_path = root / relative_url
        try:
            target_path.resolve().relative_to(root)
        except (ValueError, OSError, RuntimeError):
            fail(errors, "Invalid artifact path on manifest line {}".format(entry["line"]))
            continue
        if not os.path.isfile(target_path):
            fail(
                errors,
                "Manifest line {} references missing file: {}".format(
                    entry["line"], relative_url
                ),
            )
            continue

        check_checksum(target_path, entry, errors)
        if entry["type"] != "plugin":
            continue

        try:
            expected = framework_line(target_path, entry["artifactId"], entry=entry)
        except ValueError:
            fail(errors, "Unverified plugin identity on manifest line {}".format(entry["line"]))
            continue
        except (OSError, zipfile.BadZipFile, ET.ParseError):
            fail(errors, "Unreadable plugin descriptor on manifest line {}".format(entry["line"]))
            continue
        # Older manifests use the plugin version when no framework line is set.
        declared = entry["frameworkLine"]
        if declared is not None and not expected:
            fail(errors, "Unverified plugin framework on manifest line {}".format(entry["line"]))
            continue
        if expected and declared is None:
            version = entry["version"]
            if version == expected or version.startswith((expected + ".", expected + "-")):
                declared = expected
        if expected and declared != expected:
            fail(errors, "Framework line mismatch on manifest line {} (expected {})".format(
                entry["line"], expected))

        version_dir = os.path.dirname(target_path)
        manifest_jar = os.path.basename(target_path)
        newest_jar = newest_jar_in_directory(version_dir)
        if newest_jar is None:
            fail(
                errors,
                "No plugin jars found for manifest line {} in {}".format(
                    entry["line"], version_dir
                ),
            )
            continue

        if manifest_jar != newest_jar:
            fail(
                errors,
                (
                    "Stale manifest entry for {0}: manifest points to {1}, "
                    "newest local jar is {2}"
                ).format(entry["artifactId"], manifest_jar, newest_jar),
            )


def parse_args():
    parser = argparse.ArgumentParser(
        description=(
            "Validate manifest freshness and SHA-256 for each staged plugin and tool."
        )
    )
    parser.add_argument(
        "repository_root",
        help="Path to generated static repository root.",
    )
    return parser.parse_args()


def main():
    args = parse_args()
    repository_root = os.path.abspath(args.repository_root)
    errors = []

    manifest_path = os.path.join(
        repository_root, "habitv-update-manifest.properties"
    )
    entries = parse_manifest(manifest_path, errors)
    validate_manifest_entries(repository_root, entries, errors)

    if errors:
        for error in errors:
            print("ERROR:", error, file=sys.stderr)
        return 1

    print(
        "Manifest freshness validation passed: {} entries checked in {}".format(
            len(entries), manifest_path
        )
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
