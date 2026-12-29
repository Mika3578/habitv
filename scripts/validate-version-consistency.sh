#!/usr/bin/env bash
# Validate reactor version consistency (release-time bump policy).
#
# Does NOT require a SemVer bump relative to the PR base. Product PRs may
# leave the parent SNAPSHOT unchanged. A PR that already carries a bump
# still passes when every aligned module matches.
#
# Checks:
#   - Root parent version is X.Y.Z, X.Y.Z-SNAPSHOT or X.Y.Z-rc.N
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
import xml.etree.ElementTree as ET

root = sys.argv[1]
parent_re = re.compile(r"<parent\b[^>]*>.*?</parent>", re.I | re.S)
version_re = re.compile(r"<version>\s*([^<]+)\s*</version>", re.I)
artifact_re = re.compile(r"<artifactId>\s*([^<]+)\s*</artifactId>", re.I)
group_re = re.compile(r"<groupId>\s*([^<]+)\s*</groupId>", re.I)
dep_re = re.compile(r"<dependency\b[^>]*>.*?</dependency>", re.I | re.S)
supported_re = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+(-SNAPSHOT|-rc\.[1-9][0-9]*)?$")
internal_artifacts = frozenset({"api", "framework", "plugin-tester"})
INTERNAL_GROUP = "com.dabi.habitv"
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


def local_tag(tag):
    return tag.split("}", 1)[-1] if "}" in tag else tag


def project_coords(text):
    """Return (groupId, artifactId, version, parse_error).

    version is None when the POM inherits (no direct project <version>).
    parse_error is set when the POM is not well-formed XML.
    """
    try:
        elem = ET.fromstring(text)
    except ET.ParseError as exc:
        return None, None, None, "unparseable POM ({})".format(exc)
    group = art = ver = None
    for child in list(elem):
        name = local_tag(child.tag)
        if name == "groupId" and group is None and child.text:
            group = child.text.strip()
        elif name == "artifactId" and art is None and child.text:
            art = child.text.strip()
        elif name == "version" and ver is None and child.text:
            ver = child.text.strip()
        elif name == "parent":
            # Parent coords are separate; keep scanning for project version
            # regardless of element order relative to dependencies.
            continue
    return group, art, ver, None


def parent_version(text):
    m = parent_re.search(text)
    if not m:
        return None
    vm = version_re.search(m.group(0))
    return vm.group(1).strip() if vm else None


def resolve_group_id(raw):
    if raw is None:
        return None
    value = raw.strip()
    if value in ("${project.groupId}", "${project.parent.groupId}"):
        return INTERNAL_GROUP
    return value


def is_distributable_plugin(rel, art):
    if not rel.startswith("plugins/") or rel == "plugins/pom.xml":
        return False
    return art != "plugin-tester"


def strip_xml_noise(text):
    """Drop comments and CDATA so dependency scans see only live markup."""
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    text = re.sub(r"<!\[CDATA\[.*?\]\]>", "", text, flags=re.S)
    return text


def check_internal_deps(rel, text):
    # Ignore commented-out / CDATA dependency stubs.
    live = strip_xml_noise(text)
    for dep in dep_re.findall(live):
        g = group_re.search(dep)
        a = artifact_re.search(dep)
        if not a:
            continue
        artifact = a.group(1).strip()
        if artifact not in internal_artifacts:
            continue
        group = resolve_group_id(g.group(1) if g else None)
        if group is not None and group != INTERNAL_GROUP and "habitv" not in group.lower():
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


root_pom = os.path.join(root, "pom.xml")
if not os.path.isfile(root_pom):
    sys.exit("ERROR: missing root pom.xml")

root_text = open(root_pom, encoding="utf-8").read()
_, root_art, root_ver, root_err = project_coords(root_text)
if root_err:
    sys.exit("ERROR: root pom.xml: {}".format(root_err))
if not root_ver:
    sys.exit("ERROR: could not read root parent version")
if not supported_re.match(root_ver):
    errors.append(
        "root version {!r} is not X.Y.Z, X.Y.Z-SNAPSHOT or X.Y.Z-rc.N".format(root_ver)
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

    group, art, own, parse_err = project_coords(text)
    if parse_err:
        errors.append("{}: {}".format(rel, parse_err))
        continue
    if own is None:
        continue

    distributable = is_distributable_plugin(rel, art)

    if own != root_ver:
        if not distributable:
            errors.append(
                "{}: project version {} must match parent {} "
                "(only plugins/ modules may override)".format(rel, own, root_ver)
            )
            continue
        check_internal_deps(rel, text)
        continue

    # Explicit distributable plugin version may equal the parent and still
    # must follow the internal-dep rule.
    if distributable:
        check_internal_deps(rel, text)

if errors:
    print("ERROR: version consistency failed:", file=sys.stderr)
    for err in errors:
        print("  - {}".format(err), file=sys.stderr)
    sys.exit(1)

print("OK: parent and aligned modules share {}; plugin overrides look valid.".format(root_ver))
PY
