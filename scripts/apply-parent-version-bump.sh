#!/usr/bin/env bash
# Apply (or check) the parent/reactor SemVer bump without clobbering plugin
# module version overrides.
#
# Usage:
#   apply-parent-version-bump.sh --type feat
#   apply-parent-version-bump.sh --type fix --check
#   apply-parent-version-bump.sh --to 4.2.0-SNAPSHOT
#   apply-parent-version-bump.sh --to 4.2.0-rc.1
#   apply-parent-version-bump.sh --type feat --dry-run
#
# Updates:
#   - root pom.xml project <version>
#   - every child <parent><version> matching the previous parent version
#   - project <version> on aligned modules only (own version == previous parent),
#     including application, fwk/api, fwk/framework, plugin-tester
# Leaves alone (never flattens):
#   - distributable plugin artifact <version> overrides
#     (own version != previous parent, e.g. plugins/arte 4.1.4-SNAPSHOT)

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
CALC="$SCRIPT_DIR/calculate-version-bump.sh"

COMMIT_TYPE=""
TO_VERSION=""
CHECK_ONLY=0
DRY_RUN=0

usage() {
  sed -n '2,17p' "$0" | sed 's/^# \{0,1\}//'
  exit 2
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --type)
      COMMIT_TYPE="${2:-}"
      shift 2
      ;;
    --to)
      TO_VERSION="${2:-}"
      shift 2
      ;;
    --root)
      if [[ ! -d "${2:-}" ]]; then
        echo "ERROR: --root path does not exist: ${2:-}" >&2
        exit 1
      fi
      REPO_ROOT="$(cd "${2}" && pwd)"
      shift 2
      ;;
    --check)
      CHECK_ONLY=1
      shift
      ;;
    --dry-run)
      DRY_RUN=1
      shift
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

if [[ -z "$COMMIT_TYPE" && -z "$TO_VERSION" ]]; then
  echo "Provide --type <conventional-type> and/or --to <version>." >&2
  usage
fi

resolve_python() {
  local candidate user out
  for candidate in python3 python; do
    if command -v "$candidate" >/dev/null 2>&1; then
      candidate="$(command -v "$candidate")"
      # Reject Windows Store python stubs that print an install prompt.
      out="$("$candidate" -c "print(1)" 2>/dev/null || true)"
      out="${out//$'\r'/}"
      if [[ "$out" == "1" ]]; then
        printf '%s\n' "$candidate"
        return 0
      fi
    fi
  done
  if command -v py >/dev/null 2>&1; then
    out="$(py -3 -c "print(1)" 2>/dev/null || true)"
    out="${out//$'\r'/}"
    if [[ "$out" == "1" ]]; then
      # Wrap via a tiny executable path is awkward; call py -3 through env.
      printf '%s\n' "py"
      return 0
    fi
  fi
  user="${USERNAME:-${USER:-}}"
  if [[ -n "$user" ]]; then
    for candidate in \
      /c/Users/"$user"/AppData/Local/Programs/Python/Python*/python.exe \
      /mnt/c/Users/"$user"/AppData/Local/Programs/Python/Python*/python.exe
    do
      if [[ -x "$candidate" ]] || [[ -f "$candidate" ]]; then
        out="$("$candidate" -c "print(1)" 2>/dev/null || true)"
        out="${out//$'\r'/}"
        if [[ "$out" == "1" ]]; then
          printf '%s\n' "$candidate"
          return 0
        fi
      fi
    done
  fi
  return 1
}

PY_BIN="$(resolve_python || true)"
if [[ -z "${PY_BIN:-}" ]]; then
  echo "python3 or python is required" >&2
  exit 1
fi

run_python() {
  if [[ "$PY_BIN" == "py" ]]; then
    py -3 "$@"
  else
    "$PY_BIN" "$@"
  fi
}

root_version() {
  # First <version>…</version> after <artifactId>parent</artifactId> in root POM.
  run_python - "$REPO_ROOT/pom.xml" <<'PY'
import re, sys
text = open(sys.argv[1], encoding="utf-8").read()
m = re.search(
    r"<artifactId>\s*parent\s*</artifactId>\s*<version>\s*([^<]+)\s*</version>",
    text,
    re.I | re.S,
)
if not m:
    # Fallback: first project-level version under project coordinates.
    m = re.search(r"<version>\s*([^<]+)\s*</version>", text)
if not m:
    sys.exit("Could not read root parent version from pom.xml")
print(m.group(1).strip())
PY
}

is_supported_version() {
  [[ "$1" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-SNAPSHOT|-rc\.[1-9][0-9]*)?$ ]]
}

FROM_VERSION="$(root_version)"

if [[ -n "$TO_VERSION" ]] && ! is_supported_version "$TO_VERSION"; then
  echo "ERROR: invalid --to version: $TO_VERSION" >&2
  echo "  Expected format: X.Y.Z, X.Y.Z-SNAPSHOT or X.Y.Z-rc.N" >&2
  exit 1
fi

if [[ -n "$COMMIT_TYPE" ]]; then
  OUTPUT="$("$CALC" "$COMMIT_TYPE" "$FROM_VERSION")"
  BUMP_TYPE="$(printf '%s' "$OUTPUT" | cut -d'|' -f1)"
  EXPECTED="$(printf '%s' "$OUTPUT" | cut -d'|' -f2)"
else
  BUMP_TYPE="MANUAL"
  EXPECTED="$TO_VERSION"
fi

if [[ -n "$TO_VERSION" && "$TO_VERSION" != "$EXPECTED" && -n "$COMMIT_TYPE" ]]; then
  echo "Note: --to $TO_VERSION overrides calculated $EXPECTED from type $COMMIT_TYPE" >&2
  EXPECTED="$TO_VERSION"
elif [[ -n "$TO_VERSION" && -z "$COMMIT_TYPE" ]]; then
  EXPECTED="$TO_VERSION"
fi

echo "Parent version: $FROM_VERSION"
echo "Bump: $BUMP_TYPE → $EXPECTED"

# Verify every child <parent><version> equals the expected parent/application version.
check_child_parent_versions() {
  local expected="$1"
  run_python - "$REPO_ROOT" "$expected" <<'PY'
import os, re, sys
root, expected = sys.argv[1], sys.argv[2]
stale = []
parent_re = re.compile(r"<parent\b[^>]*>.*?</parent>", re.I | re.S)
version_re = re.compile(r"<version>\s*([^<]+)\s*</version>", re.I)
for dirpath, dirnames, filenames in os.walk(root):
    dirnames[:] = [
        d
        for d in dirnames
        if d not in (".git", "target", "node_modules", "agent_space", ".venv")
    ]
    if "pom.xml" not in filenames:
        continue
    path = os.path.join(dirpath, "pom.xml")
    if os.path.normpath(path) == os.path.normpath(os.path.join(root, "pom.xml")):
        continue
    text = open(path, encoding="utf-8").read()
    for block in parent_re.findall(text):
        m = version_re.search(block)
        if not m:
            continue
        ver = m.group(1).strip()
        if ver != expected:
            stale.append((os.path.relpath(path, root).replace("\\", "/"), ver))
if stale:
    for rel, ver in stale:
        print("ERROR: stale parent version in {}: {} (expected {})".format(rel, ver, expected), file=sys.stderr)
    sys.exit(1)
print("OK: child parent versions match {}.".format(expected))
PY
}

if [[ "$BUMP_TYPE" == "NONE" && -z "$TO_VERSION" ]]; then
  echo "No parent version change required for this commit type."
  if [[ "$FROM_VERSION" != "$EXPECTED" ]]; then
    echo "ERROR: root version $FROM_VERSION differs from expected unchanged $EXPECTED" >&2
    exit 1
  fi
  check_child_parent_versions "$EXPECTED"
  exit 0
fi

if [[ "$CHECK_ONLY" -eq 1 ]]; then
  if [[ "$FROM_VERSION" != "$EXPECTED" ]]; then
    echo "ERROR: parent version mismatch." >&2
    echo "  expected: $EXPECTED" >&2
    echo "  actual:   $FROM_VERSION" >&2
    echo "Apply with: bash scripts/apply-parent-version-bump.sh --type ${COMMIT_TYPE:-fix}" >&2
    echo "After apply, verify with: bash scripts/apply-parent-version-bump.sh --to $EXPECTED --check" >&2
    exit 1
  fi
  echo "OK: parent version matches expected bump."
  check_child_parent_versions "$EXPECTED"
  exit 0
fi

if [[ "$FROM_VERSION" == "$EXPECTED" ]]; then
  echo "Already at $EXPECTED; nothing to do."
  exit 0
fi

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo "Dry-run: would update root project version and child <parent><version> from $FROM_VERSION to $EXPECTED"
  exit 0
fi

run_python - "$REPO_ROOT" "$FROM_VERSION" "$EXPECTED" <<'PY'
import os, re, sys
import xml.etree.ElementTree as ET

root, old, new = sys.argv[1], sys.argv[2], sys.argv[3]
old_re = re.escape(old)
new_esc = new
changed = []

def update_root(path):
    text = open(path, encoding="utf-8").read()
    # Project coordinates: groupId, artifactId parent, version
    updated, n = re.subn(
        r"(<artifactId>\s*parent\s*</artifactId>\s*<version>\s*)"
        + old_re
        + r"(\s*</version>)",
        r"\g<1>" + new_esc + r"\2",
        text,
        count=1,
        flags=re.I | re.S,
    )
    if n == 0:
        updated, n = re.subn(
            r"(<version>\s*)" + old_re + r"(\s*</version>)",
            r"\g<1>" + new_esc + r"\2",
            text,
            count=1,
            flags=re.I,
        )
    if n:
        open(path, "w", encoding="utf-8", newline="\n").write(updated)
        changed.append(os.path.relpath(path, root))

def blank_xml_noise(text):
    """Blank comments, CDATA, and PIs with spaces so offsets stay aligned.

    Markup inside those regions must not affect the depth walk (for example
    a ``<br>`` inside CDATA, or a commented ``<version>`` stub).
    """
    def blank(m):
        return " " * (m.end() - m.start())

    text = re.sub(r"<!--.*?-->", blank, text, flags=re.S)
    text = re.sub(r"<!\[CDATA\[.*?\]\]>", blank, text, flags=re.S)
    text = re.sub(r"<\?.*?\?>", blank, text, flags=re.S)
    return text

def local_tag(tag):
    return tag.split("}", 1)[-1] if "}" in tag else tag

def project_version_span(text):
    """Return (start, end, value) for a direct <project><version> child only.

    Independent of sibling order (e.g. after </modules>). Ignores nested
    versions under build/reporting/dependencies. Comments/CDATA/PIs are
    blanked so stubs or markup inside them cannot win. Self-closing tags
    (``<properties />``, attributed empty elements) do not change depth.
    """
    try:
        elem = ET.fromstring(text)
    except ET.ParseError:
        return None
    et_ver = None
    for child in list(elem):
        if local_tag(child.tag) == "version" and child.text:
            et_ver = child.text.strip()
            break
    if et_ver is None:
        return None

    blanked = blank_xml_noise(text)
    proj = re.search(r"<project\b[^>]*>", blanked, flags=re.I)
    if not proj:
        return None
    # Match a full tag; detect self-close from the matched text so a trailing
    # "/" is not swallowed by a greedy attribute group (e.g. "<properties />").
    tag_re = re.compile(r"<(/?)([\w:.-]+)(?:\s[^>]*)?\s*/?\s*>", re.I)
    depth = 1
    i = proj.end()
    while True:
        m = tag_re.search(blanked, i)
        if not m:
            break
        closing, raw_name = m.group(1), m.group(2)
        name = raw_name.split(":")[-1].lower()
        self_close = (not closing) and bool(re.search(r"/\s*>\s*$", m.group(0)))
        if closing:
            depth -= 1
            i = m.end()
            if depth <= 0:
                break
            continue
        if self_close:
            i = m.end()
            continue
        if depth == 1 and name == "version":
            close = re.search(r"</\s*[\w:.-]*version\s*>", blanked[m.end() :], flags=re.I)
            if not close:
                return None
            abs_start = m.start()
            abs_end = m.end() + close.end()
            raw = text[abs_start:abs_end]
            vm = re.search(r"<version>\s*([^<]+)\s*</version>", raw, flags=re.I)
            if not vm:
                return None
            return abs_start, abs_end, vm.group(1).strip()
        depth += 1
        i = m.end()
    return None

def is_distributable_plugin_pom(path):
    """True for plugins/<id>/pom.xml except plugin-tester and the aggregator."""
    rel = os.path.relpath(path, root).replace("\\", "/")
    if not rel.startswith("plugins/") or rel == "plugins/pom.xml":
        return False
    return rel != "plugins/plugin-tester/pom.xml"

def update_child(path):
    text = open(path, encoding="utf-8").read()
    original = text

    def repl_parent(m):
        block = m.group(0)
        block2, n = re.subn(
            r"(<version>\s*)" + old_re + r"(\s*</version>)",
            r"\g<1>" + new_esc + r"\2",
            block,
            count=1,
            flags=re.I,
        )
        return block2 if n else block

    text, _ = re.subn(
        r"<parent\b[^>]*>.*?</parent>",
        repl_parent,
        text,
        flags=re.I | re.S,
    )

    # Align project version only for modules that were aligned to the old
    # parent. Never rewrite explicit distributable plugin overrides, even
    # when their artifact version happens to equal the old parent.
    if not is_distributable_plugin_pom(path):
        span = project_version_span(original)
        if span is not None:
            start, end, own = span
            if own == old:
                span2 = project_version_span(text)
                if span2 is not None:
                    s2, e2, own2 = span2
                    if own2 == old:
                        text = (
                            text[:s2]
                            + re.sub(
                                r"(<version>\s*)" + old_re + r"(\s*</version>)",
                                r"\g<1>" + new_esc + r"\2",
                                text[s2:e2],
                                count=1,
                                flags=re.I,
                            )
                            + text[e2:]
                        )

    if text != original:
        open(path, "w", encoding="utf-8", newline="\n").write(text)
        changed.append(os.path.relpath(path, root))

update_root(os.path.join(root, "pom.xml"))
for dirpath, dirnames, filenames in os.walk(root):
    # Skip build outputs and VCS
    dirnames[:] = [
        d
        for d in dirnames
        if d not in (".git", "target", "node_modules", "agent_space", ".venv")
    ]
    if "pom.xml" not in filenames:
        continue
    path = os.path.join(dirpath, "pom.xml")
    if os.path.normpath(path) == os.path.normpath(os.path.join(root, "pom.xml")):
        continue
    update_child(path)

print("Updated {} file(s):".format(len(changed)))
for rel in sorted(changed):
    print("  " + rel.replace("\\", "/"))
if not changed:
    sys.exit("No POM files were updated; refuse empty apply.")
PY

echo "Parent version bump applied: $FROM_VERSION → $EXPECTED"
