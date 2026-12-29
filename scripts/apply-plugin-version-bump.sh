#!/usr/bin/env bash
# Raise a single distributable plugin's artifact <version> without touching
# the parent SNAPSHOT or any other module.
#
# Usage:
#   apply-plugin-version-bump.sh --plugin arte --to 4.1.5-SNAPSHOT
#   apply-plugin-version-bump.sh --plugin arte --to 4.1.5-SNAPSHOT --check
#   apply-plugin-version-bump.sh --plugin youtube --type fix
#   apply-plugin-version-bump.sh --plugin arte --to 4.1.5 --staging-dir /tmp/stage
#
# Never rewrites:
#   - root / aligned module versions
#   - other plugins
#   - <parent><version> (must already match the reactor parent)
#
# With --staging-dir, refuse silent reuse of an already-published non-SNAPSHOT
# Maven coordinate under that isolated staging tree (tests only / local checks).
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
CALC="$SCRIPT_DIR/calculate-version-bump.sh"

PLUGIN=""
TO_VERSION=""
COMMIT_TYPE=""
STAGING_DIR=""
CHECK_ONLY=0
DRY_RUN=0

usage() {
  sed -n '2,18p' "$0" | sed 's/^# \{0,1\}//'
  exit 2
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --plugin)
      PLUGIN="${2:-}"
      shift 2
      ;;
    --to)
      TO_VERSION="${2:-}"
      shift 2
      ;;
    --type)
      COMMIT_TYPE="${2:-}"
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
    --staging-dir)
      if [[ ! -d "${2:-}" ]]; then
        echo "ERROR: --staging-dir path does not exist: ${2:-}" >&2
        exit 1
      fi
      STAGING_DIR="$(cd "${2}" && pwd)"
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

if [[ -z "$PLUGIN" ]]; then
  echo "ERROR: --plugin <id> is required" >&2
  usage
fi

# Aligned helper / aggregator modules are not distributable plugin targets.
case "$PLUGIN" in
  plugin-tester|pom.xml|plugins)
    echo "ERROR: $PLUGIN is an aligned helper/aggregator, not a distributable plugin" >&2
    echo "Use scripts/apply-parent-version-bump.sh for parent/aligned modules." >&2
    exit 1
    ;;
esac

PLUGIN_POM="$REPO_ROOT/plugins/$PLUGIN/pom.xml"
if [[ ! -f "$PLUGIN_POM" ]]; then
  echo "ERROR: plugin POM not found: plugins/$PLUGIN/pom.xml" >&2
  exit 1
fi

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

read_plugin_version() {
  "$PY_BIN" - "$PLUGIN_POM" <<'PY'
import re, sys
text = open(sys.argv[1], encoding="utf-8").read()
parent = re.search(r"<parent\b[^>]*>.*?</parent>", text, re.I | re.S)
after = text[parent.end():] if parent else text
for marker in ("<dependencies>", "<dependencyManagement>", "<build>", "<profiles>"):
    idx = after.find(marker)
    if idx != -1:
        after = after[:idx]
m = re.search(r"<version>\s*([^<]+)\s*</version>", after, re.I)
if not m:
    sys.exit("Could not read project version from plugin POM")
print(m.group(1).strip())
PY
}

is_supported_version() {
  [[ "$1" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-SNAPSHOT)?$ ]]
}

FROM_VERSION="$(read_plugin_version)"

if [[ -n "$COMMIT_TYPE" ]]; then
  OUTPUT="$("$CALC" "$COMMIT_TYPE" "$FROM_VERSION")"
  EXPECTED="$(printf '%s' "$OUTPUT" | cut -d'|' -f2)"
else
  EXPECTED=""
fi

if [[ -n "$TO_VERSION" ]]; then
  if ! is_supported_version "$TO_VERSION"; then
    echo "ERROR: invalid --to version: $TO_VERSION" >&2
    exit 1
  fi
  EXPECTED="$TO_VERSION"
fi

if [[ -z "$EXPECTED" ]]; then
  echo "Provide --to <version> and/or --type <conventional-type>." >&2
  usage
fi

echo "Plugin: $PLUGIN"
echo "Artifact version: $FROM_VERSION → $EXPECTED"

if [[ "$CHECK_ONLY" -eq 1 ]]; then
  if [[ "$FROM_VERSION" != "$EXPECTED" ]]; then
    echo "ERROR: plugin version mismatch (expected $EXPECTED, actual $FROM_VERSION)" >&2
    exit 1
  fi
  echo "OK: plugin $PLUGIN is at $EXPECTED"
  exit 0
fi

if [[ -n "$STAGING_DIR" && "$EXPECTED" != *SNAPSHOT* ]]; then
  # Maven layout: groupId com.dabi.habitv → com/dabi/habitv/<plugin>/<ver>/<plugin>-<ver>.jar
  EXISTING_JAR="$STAGING_DIR/com/dabi/habitv/$PLUGIN/$EXPECTED/$PLUGIN-$EXPECTED.jar"
  if [[ -e "$EXISTING_JAR" ]]; then
    echo "ERROR: published coordinate already present in staging; refuse reuse:" >&2
    echo "  $EXISTING_JAR" >&2
    exit 1
  fi
  echo "OK: staging has no published $PLUGIN-$EXPECTED.jar (coordinate free)."
fi

if [[ "$FROM_VERSION" == "$EXPECTED" ]]; then
  echo "Already at $EXPECTED; nothing to do."
  exit 0
fi

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo "Dry-run: would set plugins/$PLUGIN project version to $EXPECTED"
  exit 0
fi

"$PY_BIN" - "$PLUGIN_POM" "$FROM_VERSION" "$EXPECTED" <<'PY'
import re, sys
path, old, new = sys.argv[1], sys.argv[2], sys.argv[3]
text = open(path, encoding="utf-8").read()
parent = re.search(r"<parent\b[^>]*>.*?</parent>", text, re.I | re.S)
if not parent:
    sys.exit("plugin POM missing <parent>")
before, block, after = text[: parent.start()], parent.group(0), text[parent.end() :]
# Replace only the first project version after parent, before dependencies/build.
head = after
tail = ""
for marker in ("<dependencies>", "<dependencyManagement>", "<build>", "<profiles>"):
    idx = head.find(marker)
    if idx != -1:
        tail = head[idx:]
        head = head[:idx]
        break
head2, n = re.subn(
    r"(<version>\s*)" + re.escape(old) + r"(\s*</version>)",
    r"\g<1>" + new + r"\2",
    head,
    count=1,
    flags=re.I,
)
if n != 1:
    sys.exit("Failed to rewrite plugin project version from {} to {}".format(old, new))
open(path, "w", encoding="utf-8", newline="\n").write(before + block + head2 + tail)
print("Updated {}".format(path))
PY

echo "Plugin artifact bump applied: $PLUGIN $FROM_VERSION → $EXPECTED"
echo "Next: build the module JAR and republish the update repository (isolated staging only in CI tests)."
