#!/usr/bin/env bash
# Validate reactor version consistency (release-time bump policy).
#
# Does NOT require a SemVer bump relative to the PR base. Product PRs may
# leave the parent SNAPSHOT unchanged. A PR that already carries a bump
# still passes when every aligned module matches.
#
# Checks:
#   - Root parent version is X.Y.Z or X.Y.Z-SNAPSHOT
#   - Every child <parent><version> equals the root parent version
#   - Non-plugin modules that declare a project <version> match the parent
#   - Plugin project <version> overrides are allowed only under plugins/
#   - Inside an overridden plugin, deps on api / framework / plugin-tester
#     must not pin a hard-coded version (use ${project.parent.version} or omit)
#
# Usage:
#   validate-version-consistency.sh
#   validate-version-consistency.sh --root /path/to/repo
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

usage() {
  sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'
  exit 2
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --root)
      if [[ ! -d "${2:-}" ]]; then
        echo "ERROR: --root path does not exist: ${2:-}" >&2
        exit 1
      fi
      REPO_ROOT="$(cd "${2}" && pwd)"
      shift 2
      ;;
    -h|--help)
      usage
      ;;
    *)
      echo "Unknown argument: $1" >&2
      usage
      ;;
  esac
done

resolve_python() {
  local candidate out
  for candidate in python3 python; do
    if command -v "$candidate" >/dev/null 2>&1; then
      out="$("$candidate" -c "print(1)" 2>/dev/null || true)"
      out="${out//$'\r'/}"
      if [[ "$out" == "1" ]]; then
        printf '%s\n' "$(command -v "$candidate")"
        return 0
      fi
    fi
  done
  return 1
}

PY_BIN="$(resolve_python || true)"
if [[ -z "${PY_BIN:-}" ]]; then
  echo "python3 or python is required" >&2
  exit 1
fi

"$PY_BIN" - "$REPO_ROOT" <<'PY'
import os
import re
import sys

root = sys.argv[1]
parent_re = re.compile(r"<parent\b[^>]*>.*?</parent>", re.I | re.S)
version_re = re.compile(r"<version>\s*([^<]+)\s*</version>", re.I)
artifact_re = re.compile(r"<artifactId>\s*([^<]+)\s*</artifactId>", re.I)
group_re = re.compile(r"<groupId>\s*([^<]+)\s*</groupId>", re.I)
dep_re = re.compile(r"<dependency\b[^>]*>.*?</dependency>", re.I | re.S)
supported_re = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+(-SNAPSHOT)?$")
internal_artifacts = frozenset({"api", "framework", "plugin-tester"})
errors = []


def walk_poms():
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [
            d
            for d in dirnames
            if d not in (".git", "target", "node_modules", "agent_space", ".venv")
        ]
        if "pom.xml" not in filenames:
            continue
        yield os.path.join(dirpath, "pom.xml")


def project_coords(text):
    """Return (groupId, artifactId, version) for the project, skipping parent."""
    parents = list(parent_re.finditer(text))
    after = text[parents[-1].end() :] if parents else text
    # Strip sections that contain dependency/plugin versions.
    for marker in (
        "<dependencies>",
        "<dependencyManagement>",
        "<build>",
        "<profiles>",
        "<reporting>",
    ):
        idx = after.find(marker)
        if idx != -1:
            after = after[:idx]
    group = group_re.search(after)
    art = artifact_re.search(after if parents else text)
    # For root, artifact may appear before version in coordinates block.
    if not parents:
        art = artifact_re.search(text)
        group = group_re.search(text)
        ver_m = None
        # Prefer version after artifactId parent.
        m = re.search(
            r"<artifactId>\s*parent\s*</artifactId>\s*<version>\s*([^<]+)\s*</version>",
            text,
            re.I | re.S,
        )
        if m:
            ver = m.group(1).strip()
        else:
            ver_m = version_re.search(text)
            ver = ver_m.group(1).strip() if ver_m else None
    else:
        ver_m = version_re.search(after)
        ver = ver_m.group(1).strip() if ver_m else None
    return (
        group.group(1).strip() if group else None,
        art.group(1).strip() if art else None,
        ver,
    )


def parent_version(text):
    m = parent_re.search(text)
    if not m:
        return None
    vm = version_re.search(m.group(0))
    return vm.group(1).strip() if vm else None


root_pom = os.path.join(root, "pom.xml")
if not os.path.isfile(root_pom):
    sys.exit("ERROR: missing root pom.xml")

root_text = open(root_pom, encoding="utf-8").read()
_, root_art, root_ver = project_coords(root_text)
if not root_ver:
    sys.exit("ERROR: could not read root parent version")
if not supported_re.match(root_ver):
    errors.append(
        "root version {!r} is not X.Y.Z or X.Y.Z-SNAPSHOT".format(root_ver)
    )

print("Parent version: {}".format(root_ver))

for path in walk_poms():
    rel = os.path.relpath(path, root).replace("\\", "/")
    if rel == "pom.xml":
        continue
    text = open(path, encoding="utf-8").read()
    pver = parent_version(text)
    if pver is None:
        errors.append("{}: missing <parent><version>".format(rel))
        continue
    if pver != root_ver:
        errors.append(
            "{}: parent version {} (expected {})".format(rel, pver, root_ver)
        )

    group, art, own = project_coords(text)
    under_plugins = rel.startswith("plugins/")
    is_plugins_aggregator = rel == "plugins/pom.xml"

    if own is None:
        continue

    if own == root_ver:
        continue

    # Divergent project version.
    if not under_plugins or is_plugins_aggregator:
        errors.append(
            "{}: project version {} must match parent {} "
            "(only plugins/ modules may override)".format(rel, own, root_ver)
        )
        continue

    # Plugin override: enforce CONTRIBUTING internal dep rule.
    for dep in dep_re.findall(text):
        g = group_re.search(dep)
        a = artifact_re.search(dep)
        if not a:
            continue
        artifact = a.group(1).strip()
        if artifact not in internal_artifacts:
            continue
        # Prefer habitv / parent group when present.
        if g and "habitv" not in g.group(1).strip().lower() and g.group(1).strip() != "com.dabi.habitv":
            continue
        vm = version_re.search(dep)
        if not vm:
            continue
        dep_ver = vm.group(1).strip()
        if dep_ver != "${project.parent.version}":
            errors.append(
                "{}: dependency {} version must be "
                "${{project.parent.version}} or omitted (found {})".format(
                    rel, artifact, dep_ver
                )
            )

if errors:
    print("ERROR: version consistency failed:", file=sys.stderr)
    for err in errors:
        print("  - {}".format(err), file=sys.stderr)
    sys.exit(1)

print("OK: parent and aligned modules share {}; plugin overrides look valid.".format(root_ver))
PY
