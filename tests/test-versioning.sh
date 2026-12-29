#!/bin/bash
# Unit tests for versioning scripts
#
# Run with: bash tests/test-versioning.sh
# Exit 0 if all tests pass, 1 if any fail

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VALIDATE_SCRIPT="$SCRIPT_DIR/scripts/validate-conventional-commit.sh"
BUMP_SCRIPT="$SCRIPT_DIR/scripts/calculate-version-bump.sh"

TESTS_PASSED=0
TESTS_FAILED=0

# Helper function to run a test
run_test() {
    local test_name="$1"
    local command="$2"
    local expected_exit="$3"  # 0 for success, 1 for failure

    echo -n "Testing: $test_name ... "

    if eval "$command" > /dev/null 2>&1; then
        actual_exit=0
    else
        actual_exit=1
    fi

    if [[ $actual_exit -eq $expected_exit ]]; then
        echo "✅"
        TESTS_PASSED=$((TESTS_PASSED + 1))
    else
        echo "❌ (expected exit $expected_exit, got $actual_exit)"
        TESTS_FAILED=$((TESTS_FAILED + 1))
    fi
}

# Helper function for version bump tests
test_bump() {
    local test_name="$1"
    local type="$2"
    local current="$3"
    local expected_output="$4"

    echo -n "Testing: $test_name ... "

    set +e
    output="$("$BUMP_SCRIPT" "$type" "$current" 2>&1)"
    status=$?
    set -e

    if [[ $status -ne 0 ]]; then
        echo "❌ (script exited $status)"
        echo "   Output: $output"
        TESTS_FAILED=$((TESTS_FAILED + 1))
        return
    fi

    if [[ "$output" == "$expected_output" ]]; then
        echo "✅"
        TESTS_PASSED=$((TESTS_PASSED + 1))
    else
        echo "❌"
        echo "   Expected: $expected_output"
        echo "   Got:      $output"
        TESTS_FAILED=$((TESTS_FAILED + 1))
    fi
}

# Helper for bump calculator failures (invalid input must not abort suite)
test_bump_failure() {
    local test_name="$1"
    local type="$2"
    local current="$3"

    echo -n "Testing: $test_name ... "

    set +e
    output="$("$BUMP_SCRIPT" "$type" "$current" 2>&1)"
    status=$?
    set -e

    if [[ $status -ne 0 ]]; then
        echo "✅"
        TESTS_PASSED=$((TESTS_PASSED + 1))
    else
        echo "❌ (expected non-zero exit, got 0)"
        echo "   Output: $output"
        TESTS_FAILED=$((TESTS_FAILED + 1))
    fi
}

# Call the validator with a literal argv message (never eval — payloads may contain $()).
test_validate_message() {
    local test_name="$1"
    local message="$2"
    local expected_exit="$3"

    echo -n "Testing: $test_name ... "

    set +e
    "$VALIDATE_SCRIPT" "$message" > /dev/null 2>&1
    local actual_exit=$?
    set -e

    if [[ $actual_exit -eq $expected_exit ]]; then
        echo "✅"
        TESTS_PASSED=$((TESTS_PASSED + 1))
    else
        echo "❌ (expected exit $expected_exit, got $actual_exit)"
        TESTS_FAILED=$((TESTS_FAILED + 1))
    fi
}

# Env passthrough must keep payload as data: no parse error, no $(...) execution.
test_env_passthrough_does_not_execute() {
    local test_name="$1"
    echo -n "Testing: $test_name ... "

    local tmpdir sentinel payload status
    tmpdir="$(mktemp -d)"
    sentinel="$tmpdir/injected"

    payload=$(cat <<EOF
feat(download-progress): add phase-aware parsing (#260)

Body with "quotes", \`backticks\`, and \$(touch '$sentinel').
<a href="https://example.test" media="(prefers-color-scheme: dark)">link</a>
EOF
)

    set +e
    COMMIT_MESSAGE="$payload" bash -c 'bash "$1" "$COMMIT_MESSAGE"' _ "$VALIDATE_SCRIPT" > /dev/null 2>&1
    status=$?
    set -e

    if [[ $status -ne 0 ]]; then
        echo "❌ (validator rejected env/argv passthrough, exit $status)"
        TESTS_FAILED=$((TESTS_FAILED + 1))
        rm -rf "$tmpdir"
        return
    fi
    if [[ -e "$sentinel" ]]; then
        echo "❌ (command substitution in message was executed)"
        TESTS_FAILED=$((TESTS_FAILED + 1))
        rm -rf "$tmpdir"
        return
    fi

    echo "✅"
    TESTS_PASSED=$((TESTS_PASSED + 1))
    rm -rf "$tmpdir"
}

# Mimic GitHub expanding a quoted expression into generated Bash source.
test_interpolated_script_is_invalid() {
    local test_name="$1"
    echo -n "Testing: $test_name ... "

    local tmpdir unsafe payload status
    tmpdir="$(mktemp -d)"
    unsafe="$tmpdir/interpolated.sh"

    payload=$(cat <<'EOF'
feat(download-progress): add phase-aware parsing (#260)

Body with "quotes", `backticks`, and $(literal text).
<a href="https://example.test" media="(prefers-color-scheme: dark)">link</a>
EOF
)

    {
        printf '%s\n' '#!/bin/bash'
        printf 'bash %q "' "$VALIDATE_SCRIPT"
        printf '%s' "$payload"
        printf '"\n'
    } > "$unsafe"

    set +e
    bash "$unsafe" > /dev/null 2>&1
    status=$?
    set -e

    if [[ $status -eq 0 ]]; then
        echo "❌ (interpolated script unexpectedly parsed)"
        TESTS_FAILED=$((TESTS_FAILED + 1))
        rm -rf "$tmpdir"
        return
    fi

    echo "✅"
    TESTS_PASSED=$((TESTS_PASSED + 1))
    rm -rf "$tmpdir"
}

assert_workflow_uses_env_for_commit_message() {
    local test_name="$1"
    local workflow="$SCRIPT_DIR/.github/workflows/validate-versions.yml"
    echo -n "Testing: $test_name ... "

    if grep -F 'validate-conventional-commit.sh "${{ steps.commit.outputs.message }}"' "$workflow" > /dev/null; then
        echo "❌ (workflow still interpolates the commit message into Bash source)"
        TESTS_FAILED=$((TESTS_FAILED + 1))
        return
    fi
    if ! grep -F 'COMMIT_MESSAGE: ${{ steps.commit.outputs.message }}' "$workflow" > /dev/null; then
        echo "❌ (workflow does not pass the commit message through env)"
        TESTS_FAILED=$((TESTS_FAILED + 1))
        return
    fi
    if ! grep -F 'bash scripts/validate-conventional-commit.sh "$COMMIT_MESSAGE"' "$workflow" > /dev/null; then
        echo "❌ (Validate format does not invoke the script with \$COMMIT_MESSAGE)"
        TESTS_FAILED=$((TESTS_FAILED + 1))
        return
    fi

    echo "✅"
    TESTS_PASSED=$((TESTS_PASSED + 1))
}

echo ""
echo "=== Conventional Commits Validation Tests ==="
echo ""

# Valid commits
run_test "Valid: feat(core)" \
    "$VALIDATE_SCRIPT 'feat(core): add new feature'" \
    0

run_test "Valid: fix(ffmpeg-exporter)" \
    "$VALIDATE_SCRIPT 'fix(ffmpeg-exporter): handle codec error'" \
    0

run_test "Valid: refactor(framework)" \
    "$VALIDATE_SCRIPT 'refactor(framework): simplify plugin loader'" \
    0

run_test "Valid: with BREAKING CHANGE footer" \
    "$VALIDATE_SCRIPT \$'feat(core): rename IProvider interface\n\nBREAKING CHANGE: IProvider.getEpisodes() renamed to retrieve()'" \
    0

run_test "Valid: breaking via ! syntax" \
    "$VALIDATE_SCRIPT 'feat(core)!: rename API interface'" \
    0

run_test "Valid: fix breaking via ! syntax" \
    "$VALIDATE_SCRIPT 'fix(download)!: change retry contract'" \
    0

run_test "Valid: style(scope)" \
    "$VALIDATE_SCRIPT 'style(format): normalize whitespace'" \
    0

run_test "Valid: revert(scope)" \
    "$VALIDATE_SCRIPT 'revert(versioning): revert previous versioning change'" \
    0

run_test "Valid: style breaking via ! syntax" \
    "$VALIDATE_SCRIPT 'style(format)!: change formatting contract'" \
    0

run_test "Valid: revert breaking via ! syntax" \
    "$VALIDATE_SCRIPT 'revert(versioning)!: revert public behavior change'" \
    0

# Invalid commits
run_test "Invalid: missing scope" \
    "$VALIDATE_SCRIPT 'feat: add feature'" \
    1

run_test "Invalid: empty subject" \
    "$VALIDATE_SCRIPT 'fix(core):'" \
    1

run_test "Invalid: unknown type" \
    "$VALIDATE_SCRIPT 'unknown(core): subject'" \
    1

run_test "Invalid: empty message" \
    "$VALIDATE_SCRIPT ''" \
    1

test_validate_message "Valid: multiline body with parentheses, quotes, backticks, and \$() text" \
    $'feat(test): validate message\n\nBody with (#260), "quotes", `backticks`, and $(literal text)' \
    0

test_env_passthrough_does_not_execute "Env/argv passthrough does not execute message metacharacters"

test_interpolated_script_is_invalid "Quoted interpolation of a PR-like body is invalid Bash"

assert_workflow_uses_env_for_commit_message "Workflow passes commit message via env, not run-script interpolation"

echo ""
echo "=== Version Bump Calculation Tests ==="
echo ""

# MINOR bumps (feat)
test_bump "MINOR: 4.2.0 → 4.3.0" \
    "feat" "4.2.0" \
    "MINOR|4.3.0"

test_bump "MINOR: 1.0.0 → 1.1.0" \
    "feat" "1.0.0" \
    "MINOR|1.1.0"

# PATCH bumps (fix, refactor, perf)
test_bump "PATCH (fix): 2.0.0 → 2.0.1" \
    "fix" "2.0.0" \
    "PATCH|2.0.1"

test_bump "PATCH (refactor): 4.2.5 → 4.2.6" \
    "refactor" "4.2.5" \
    "PATCH|4.2.6"

test_bump "PATCH (perf): 1.2.3 → 1.2.4" \
    "perf" "1.2.3" \
    "PATCH|1.2.4"

# MAJOR bumps (breaking-change)
test_bump "MAJOR: 4.2.0 → 5.0.0" \
    "breaking-change" "4.2.0" \
    "MAJOR|5.0.0"

test_bump "MAJOR: 1.5.3 → 2.0.0" \
    "breaking-change" "1.5.3" \
    "MAJOR|2.0.0"

# NO bump (chore, docs, test)
test_bump "NONE (chore): 4.2.0 stays 4.2.0" \
    "chore" "4.2.0" \
    "NONE|4.2.0"

test_bump "NONE (docs): 1.0.0 stays 1.0.0" \
    "docs" "1.0.0" \
    "NONE|1.0.0"

test_bump "NONE (style): 4.2.0 stays 4.2.0" \
    "style" "4.2.0" \
    "NONE|4.2.0"

test_bump "NONE (revert): 1.0.0 stays 1.0.0" \
    "revert" "1.0.0" \
    "NONE|1.0.0"

test_bump_failure "Invalid type aborts calculator with non-zero exit" \
    "unknown" "4.2.0"

# Preserve -SNAPSHOT
test_bump "PATCH with -SNAPSHOT: 4.2.0-SNAPSHOT → 4.2.1-SNAPSHOT" \
    "fix" "4.2.0-SNAPSHOT" \
    "PATCH|4.2.1-SNAPSHOT"

test_bump "MINOR with -SNAPSHOT: 4.2.0-SNAPSHOT → 4.3.0-SNAPSHOT" \
    "feat" "4.2.0-SNAPSHOT" \
    "MINOR|4.3.0-SNAPSHOT"

test_bump "MAJOR with -SNAPSHOT: 4.2.0-SNAPSHOT → 5.0.0-SNAPSHOT" \
    "breaking-change" "4.2.0-SNAPSHOT" \
    "MAJOR|5.0.0-SNAPSHOT"

echo ""
echo "=== apply-parent-version-bump.sh ==="
APPLY_SCRIPT="$SCRIPT_DIR/scripts/apply-parent-version-bump.sh"

APPLY_FIXTURE="$(mktemp -d)"
cleanup_apply_fixture() {
  rm -rf "$APPLY_FIXTURE"
}
trap cleanup_apply_fixture EXIT

mkdir -p "$APPLY_FIXTURE/plugins/demo" "$APPLY_FIXTURE/plugins/arte" \
  "$APPLY_FIXTURE/plugins/francetv" "$APPLY_FIXTURE/plugins/plugin-tester" \
  "$APPLY_FIXTURE/fwk/api" "$APPLY_FIXTURE/application/app"
cat > "$APPLY_FIXTURE/pom.xml" <<'EOF'
<project>
  <groupId>com.dabi.habitv</groupId>
  <artifactId>parent</artifactId>
  <version>1.0.0-SNAPSHOT</version>
  <packaging>pom</packaging>
</project>
EOF
cat > "$APPLY_FIXTURE/plugins/demo/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.0.0-SNAPSHOT</version>
  </parent>
  <artifactId>demo</artifactId>
  <version>1.0.1-SNAPSHOT</version>
</project>
EOF
cat > "$APPLY_FIXTURE/plugins/arte/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.0.0-SNAPSHOT</version>
  </parent>
  <artifactId>arte</artifactId>
  <version>4.1.4-SNAPSHOT</version>
</project>
EOF
cat > "$APPLY_FIXTURE/plugins/francetv/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.0.0-SNAPSHOT</version>
  </parent>
  <artifactId>francetv</artifactId>
  <version>4.1.5-SNAPSHOT</version>
</project>
EOF
cat > "$APPLY_FIXTURE/plugins/plugin-tester/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.0.0-SNAPSHOT</version>
  </parent>
  <artifactId>plugin-tester</artifactId>
  <version>1.0.0-SNAPSHOT</version>
</project>
EOF
cat > "$APPLY_FIXTURE/fwk/api/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.0.0-SNAPSHOT</version>
  </parent>
  <artifactId>api</artifactId>
  <version>1.0.0-SNAPSHOT</version>
</project>
EOF
cat > "$APPLY_FIXTURE/application/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.0.0-SNAPSHOT</version>
  </parent>
  <artifactId>application</artifactId>
  <version>1.0.0-SNAPSHOT</version>
</project>
EOF
cat > "$APPLY_FIXTURE/application/app/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>application</artifactId>
    <version>1.0.0-SNAPSHOT</version>
  </parent>
  <artifactId>app</artifactId>
</project>
EOF

echo -n "Testing: apply --root rejects missing path ... "
if bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE/missing-root" --type feat --check >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi

echo -n "Testing: apply --check fails before bump ... "
if bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --type feat --check >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi

echo -n "Testing: apply feat bumps aligned modules and preserves plugin overrides ... "
bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --type feat >/dev/null
root_v="$(sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' "$APPLY_FIXTURE/pom.xml" | head -n1 | tr -d '[:space:]')"
parent_v="$(tr '\n' ' ' < "$APPLY_FIXTURE/plugins/demo/pom.xml" | sed -n 's/.*<parent>\(.*\)<\/parent>.*/\1/p' | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | head -n1 | tr -d '[:space:]')"
plugin_v="$(grep -n '<version>' "$APPLY_FIXTURE/plugins/demo/pom.xml" | tail -n1 | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | tr -d '[:space:]')"
arte_v="$(grep -n '<version>' "$APPLY_FIXTURE/plugins/arte/pom.xml" | tail -n1 | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | tr -d '[:space:]')"
ftv_v="$(grep -n '<version>' "$APPLY_FIXTURE/plugins/francetv/pom.xml" | tail -n1 | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | tr -d '[:space:]')"
api_v="$(tr '\n' ' ' < "$APPLY_FIXTURE/fwk/api/pom.xml" | sed -n 's/.*<\/parent>\(.*\)/\1/p' | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | head -n1 | tr -d '[:space:]')"
tester_v="$(tr '\n' ' ' < "$APPLY_FIXTURE/plugins/plugin-tester/pom.xml" | sed -n 's/.*<\/parent>\(.*\)/\1/p' | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | head -n1 | tr -d '[:space:]')"
app_proj="$(tr '\n' ' ' < "$APPLY_FIXTURE/application/pom.xml" | sed -n 's/.*<\/parent>\(.*\)/\1/p' | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | head -n1 | tr -d '[:space:]')"
app_parent="$(tr '\n' ' ' < "$APPLY_FIXTURE/application/app/pom.xml" | sed -n 's/.*<parent>\(.*\)<\/parent>.*/\1/p' | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | head -n1 | tr -d '[:space:]')"
if [[ "$root_v" == "1.1.0-SNAPSHOT" && "$parent_v" == "1.1.0-SNAPSHOT" \
  && "$plugin_v" == "1.0.1-SNAPSHOT" && "$arte_v" == "4.1.4-SNAPSHOT" && "$ftv_v" == "4.1.5-SNAPSHOT" \
  && "$api_v" == "1.1.0-SNAPSHOT" && "$tester_v" == "1.1.0-SNAPSHOT" \
  && "$app_proj" == "1.1.0-SNAPSHOT" && "$app_parent" == "1.1.0-SNAPSHOT" ]]; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌ (root=$root_v parent=$parent_v demo=$plugin_v arte=$arte_v ftv=$ftv_v api=$api_v tester=$tester_v app_proj=$app_proj app=$app_parent)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi
echo -n "Testing: apply --check passes after bump ... "
if bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 1.1.0-SNAPSHOT --check >/dev/null 2>&1; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: apply --to rejects malformed version ... "
if bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 'not-a-version' --check >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi

echo -n "Testing: apply --check fails on stale child parent ... "
# Root already at 1.1.0-SNAPSHOT; revert one child parent to stale.
python3 - "$APPLY_FIXTURE/application/app/pom.xml" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read().replace("1.1.0-SNAPSHOT", "1.0.0-SNAPSHOT", 1)
open(path, "w", encoding="utf-8", newline="\n").write(text)
PY
if bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 1.1.0-SNAPSHOT --check >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi

echo ""
echo "=== validate-version-consistency.sh ==="
CONSISTENCY_SCRIPT="$SCRIPT_DIR/scripts/validate-version-consistency.sh"

# Repair stale child so the fixture is consistent at 1.1.0-SNAPSHOT again.
python3 - "$APPLY_FIXTURE/application/app/pom.xml" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read().replace("1.0.0-SNAPSHOT", "1.1.0-SNAPSHOT", 1)
open(path, "w", encoding="utf-8", newline="\n").write(text)
PY

echo -n "Testing: consistency OK for aligned fixture with plugin override ... "
if bash "$CONSISTENCY_SCRIPT" --root "$APPLY_FIXTURE" >/dev/null 2>&1; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: consistency fails on stale child parent ... "
python3 - "$APPLY_FIXTURE/application/app/pom.xml" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read().replace("1.1.0-SNAPSHOT", "1.0.0-SNAPSHOT", 1)
open(path, "w", encoding="utf-8", newline="\n").write(text)
PY
if bash "$CONSISTENCY_SCRIPT" --root "$APPLY_FIXTURE" >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi
# restore
python3 - "$APPLY_FIXTURE/application/app/pom.xml" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read().replace("1.0.0-SNAPSHOT", "1.1.0-SNAPSHOT", 1)
open(path, "w", encoding="utf-8", newline="\n").write(text)
PY

echo -n "Testing: consistency fails when non-plugin diverges ... "
python3 - "$APPLY_FIXTURE/application/pom.xml" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read()
# Change only the project version after </parent>, leave parent block alone.
import re
def repl(m):
    return m.group(1) + "9.9.9-SNAPSHOT" + m.group(2)
text2, n = re.subn(
    r"(</parent>\s*<artifactId>\s*application\s*</artifactId>\s*<version>\s*)[^<]+(\s*</version>)",
    repl,
    text,
    count=1,
    flags=re.I | re.S,
)
if n != 1:
    raise SystemExit("fixture rewrite failed")
open(path, "w", encoding="utf-8", newline="\n").write(text2)
PY
if bash "$CONSISTENCY_SCRIPT" --root "$APPLY_FIXTURE" >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi

echo -n "Testing: consistency fails on hard-coded internal plugin dep ... "
python3 - "$APPLY_FIXTURE/plugins/demo/pom.xml" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read()
if "<dependencies>" not in text:
    text = text.replace(
        "</project>",
        """  <dependencies>
    <dependency>
      <groupId>com.dabi.habitv</groupId>
      <artifactId>framework</artifactId>
      <version>1.0.0-SNAPSHOT</version>
    </dependency>
  </dependencies>
</project>""",
    )
else:
    text = text.replace(
        "</dependencies>",
        """    <dependency>
      <groupId>com.dabi.habitv</groupId>
      <artifactId>framework</artifactId>
      <version>1.0.0-SNAPSHOT</version>
    </dependency>
  </dependencies>""",
    )
open(path, "w", encoding="utf-8", newline="\n").write(text)
PY
# Restore application project version so only the plugin dep fails.
python3 - "$APPLY_FIXTURE/application/pom.xml" <<'PY'
import sys, re
path = sys.argv[1]
text = open(path, encoding="utf-8").read()
text2, n = re.subn(
    r"(</parent>\s*<artifactId>\s*application\s*</artifactId>\s*<version>\s*)[^<]+(\s*</version>)",
    r"\g<1>1.1.0-SNAPSHOT\2",
    text,
    count=1,
    flags=re.I | re.S,
)
open(path, "w", encoding="utf-8", newline="\n").write(text2)
PY
if bash "$CONSISTENCY_SCRIPT" --root "$APPLY_FIXTURE" >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi

echo -n "Testing: consistency accepts parent bump already on tree ... "
# Simulate a PR that already bumped parent: whole tree at 1.2.0-SNAPSHOT
# except plugin override remains 1.0.1-SNAPSHOT.
bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 1.2.0-SNAPSHOT >/dev/null
# Fix demo plugin dep to use property after previous hard-code test.
python3 - "$APPLY_FIXTURE/plugins/demo/pom.xml" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read().replace(
    "<version>1.0.0-SNAPSHOT</version>",
    "<version>${project.parent.version}</version>",
)
open(path, "w", encoding="utf-8", newline="\n").write(text)
PY
if bash "$CONSISTENCY_SCRIPT" --root "$APPLY_FIXTURE" >/dev/null 2>&1; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: release candidate parent applies and stays consistent ... "
RC_FIXTURE="$APPLY_FIXTURE/rc"
mkdir -p "$RC_FIXTURE"
cp -r "$APPLY_FIXTURE/pom.xml" "$APPLY_FIXTURE/plugins" "$APPLY_FIXTURE/fwk" "$APPLY_FIXTURE/application" "$RC_FIXTURE/"
if bash "$APPLY_SCRIPT" --root "$RC_FIXTURE" --to 1.2.0-rc.1 >/dev/null 2>&1 \
  && bash "$APPLY_SCRIPT" --root "$RC_FIXTURE" --to 1.2.0-rc.1 --check >/dev/null 2>&1 \
  && bash "$CONSISTENCY_SCRIPT" --root "$RC_FIXTURE" >/dev/null 2>&1; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

for bad_version in 1.2.0-rc1 1.2.0-rc.0 1.2.0-RC.1 1.2.0-rc.1-SNAPSHOT; do
  run_test "apply rejects malformed candidate $bad_version" \
    "bash '$APPLY_SCRIPT' --root '$RC_FIXTURE' --to $bad_version --dry-run" \
    1
done

# The updater orders "-rc.N" after the final version, so plugins never use it.
run_test "plugin bump rejects a release candidate version" \
  "bash '$SCRIPT_DIR/scripts/apply-plugin-version-bump.sh' --root '$RC_FIXTURE' --plugin arte --to 4.1.5-rc.1 --dry-run" \
  1
rm -rf "$RC_FIXTURE"

echo ""
echo "=== apply-plugin-version-bump.sh ==="
PLUGIN_APPLY="$SCRIPT_DIR/scripts/apply-plugin-version-bump.sh"

# Reset a fresh mini-reactor for plugin-scoped bumps (already at 1.2.0-SNAPSHOT
# from earlier apply). Capture pre-bump fingerprints of parent + francetv.
parent_before="$(cksum "$APPLY_FIXTURE/pom.xml" | awk '{print $1" "$2}')"
ftv_before="$(cksum "$APPLY_FIXTURE/plugins/francetv/pom.xml" | awk '{print $1" "$2}')"
arte_before="$(grep -n '<version>' "$APPLY_FIXTURE/plugins/arte/pom.xml" | tail -n1 | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | tr -d '[:space:]')"

echo -n "Testing: Arte bump does not modify FranceTV or parent ... "
bash "$PLUGIN_APPLY" --root "$APPLY_FIXTURE" --plugin arte --to 4.1.5-SNAPSHOT >/dev/null
arte_after="$(grep -n '<version>' "$APPLY_FIXTURE/plugins/arte/pom.xml" | tail -n1 | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | tr -d '[:space:]')"
parent_after="$(cksum "$APPLY_FIXTURE/pom.xml" | awk '{print $1" "$2}')"
ftv_after="$(cksum "$APPLY_FIXTURE/plugins/francetv/pom.xml" | awk '{print $1" "$2}')"
ftv_ver="$(grep -n '<version>' "$APPLY_FIXTURE/plugins/francetv/pom.xml" | tail -n1 | sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' | tr -d '[:space:]')"
root_still="$(sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' "$APPLY_FIXTURE/pom.xml" | head -n1 | tr -d '[:space:]')"
if [[ "$arte_before" == "4.1.4-SNAPSHOT" && "$arte_after" == "4.1.5-SNAPSHOT" \
  && "$parent_before" == "$parent_after" && "$ftv_before" == "$ftv_after" \
  && "$ftv_ver" == "4.1.5-SNAPSHOT" && "$root_still" == "1.2.0-SNAPSHOT" ]]; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌ (arte $arte_before→$arte_after root=$root_still ftv=$ftv_ver parent_ck=$parent_before/$parent_after)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: ordinary PR retains existing SNAPSHOT (consistency without bump) ... "
# Tree already consistent at parent 1.2.0-SNAPSHOT with plugin overrides; no bump required.
if bash "$CONSISTENCY_SCRIPT" --root "$APPLY_FIXTURE" >/dev/null 2>&1; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo ""
echo "=== Updater major.minor eligibility (documented filter) ==="
echo -n "Testing: incompatible plugins identified by major.minor prefix ... "
# Mirrors FindArtifactUtils.getVersionMaj + isVersionEligible: core 4.3.x
# only accepts remote plugin versions starting with "4.3".
set +e
python3 - <<'PY'
def version_maj(core):
    parts = core.split(".")
    return parts[0] + "." + parts[1]

def eligible(version, core):
    maj = version_maj(core)
    return version.startswith(maj)

core = "4.3.3-SNAPSHOT"
assert eligible("4.3.1-SNAPSHOT", core)
assert not eligible("4.1.4-SNAPSHOT", core), "4.1.x must be incompatible with core 4.3"
assert not eligible("4.2.1-SNAPSHOT", core)
print("ok")
PY
maj_status=$?
set -e
if [[ $maj_status -eq 0 ]]; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo ""
echo "=== Published coordinate reuse guard (isolated staging) ==="
STAGING="$(mktemp -d)"
mkdir -p "$STAGING/com/dabi/habitv/arte/4.1.5"
printf 'fake' > "$STAGING/com/dabi/habitv/arte/4.1.5/arte-4.1.5.jar"

echo -n "Testing: refuse silent reuse of published stable coordinate ... "
if bash "$PLUGIN_APPLY" --root "$APPLY_FIXTURE" --plugin arte --to 4.1.5 --staging-dir "$STAGING" >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi

echo -n "Testing: free staging coordinate allows dry-run target ... "
rm -f "$STAGING/com/dabi/habitv/arte/4.1.5/arte-4.1.5.jar"
if bash "$PLUGIN_APPLY" --root "$APPLY_FIXTURE" --plugin arte --to 4.1.6 --staging-dir "$STAGING" --dry-run >/dev/null 2>&1; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi
rm -rf "$STAGING"

echo -n "Testing: plugin-tester rejected as plugin bump target ... "
if bash "$PLUGIN_APPLY" --root "$APPLY_FIXTURE" --plugin plugin-tester --to 1.2.1-SNAPSHOT >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi

echo -n "Testing: parent bump preserves plugin override equal to old parent ... "
# Fresh distributable override whose artifact version equals the current parent.
cat > "$APPLY_FIXTURE/plugins/demo/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.2.0-SNAPSHOT</version>
  </parent>
  <artifactId>demo</artifactId>
  <version>1.2.0-SNAPSHOT</version>
</project>
EOF
bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 1.3.0-SNAPSHOT >/dev/null
demo_own="$(python3 - "$APPLY_FIXTURE/plugins/demo/pom.xml" <<'PY'
import re, sys
text = open(sys.argv[1], encoding="utf-8").read()
parent = re.search(r"<parent\b[^>]*>.*?</parent>", text, re.I | re.S)
after = text[parent.end():]
m = re.search(r"<version>\s*([^<]+)\s*</version>", after, re.I)
print(m.group(1).strip() if m else "")
PY
)"
root_now="$(sed -n 's/.*<version>\([^<]*\)<\/version>.*/\1/p' "$APPLY_FIXTURE/pom.xml" | head -n1 | tr -d '[:space:]')"
if [[ "$root_now" == "1.3.0-SNAPSHOT" && "$demo_own" == "1.2.0-SNAPSHOT" ]]; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌ (root=$root_now demo=$demo_own)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: consistency rejects hard-coded dep when plugin version equals parent ... "
mkdir -p "$APPLY_FIXTURE/plugins/equal"
cat > "$APPLY_FIXTURE/plugins/equal/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.3.0-SNAPSHOT</version>
  </parent>
  <artifactId>equal</artifactId>
  <version>1.3.0-SNAPSHOT</version>
  <dependencies>
    <dependency>
      <groupId>${project.groupId}</groupId>
      <artifactId>api</artifactId>
      <version>1.2.0-SNAPSHOT</version>
    </dependency>
  </dependencies>
</project>
EOF
if bash "$CONSISTENCY_SCRIPT" --root "$APPLY_FIXTURE" >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi
rm -rf "$APPLY_FIXTURE/plugins/equal"

echo -n "Testing: parent bump ignores commented version stubs ... "
python3 - "$APPLY_FIXTURE/application/pom.xml" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read()
# Insert a commented old version before the live project version.
needle = "</parent>"
idx = text.find(needle)
if idx == -1:
    raise SystemExit("no parent")
insert_at = idx + len(needle)
stub = "\n  <!-- <version>0.9.0-SNAPSHOT</version> -->"
text = text[:insert_at] + stub + text[insert_at:]
open(path, "w", encoding="utf-8", newline="\n").write(text)
PY
bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 1.4.0-SNAPSHOT >/dev/null
app_own="$(python3 - "$APPLY_FIXTURE/application/pom.xml" <<'PY'
import re, sys
text = open(sys.argv[1], encoding="utf-8").read()
text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
parent = re.search(r"<parent\b[^>]*>.*?</parent>", text, re.I | re.S)
after = text[parent.end():]
m = re.search(r"<version>\s*([^<]+)\s*</version>", after, re.I)
print(m.group(1).strip() if m else "")
PY
)"
if [[ "$app_own" == "1.4.0-SNAPSHOT" ]]; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌ (app_own=$app_own)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: parent bump finds version after modules section ... "
cat > "$APPLY_FIXTURE/application/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.4.0-SNAPSHOT</version>
  </parent>
  <artifactId>application</artifactId>
  <modules>
    <module>app</module>
  </modules>
  <version>1.4.0-SNAPSHOT</version>
</project>
EOF
bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 1.5.0-SNAPSHOT >/dev/null
app_after="$(python3 - "$APPLY_FIXTURE/application/pom.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
elem = ET.parse(sys.argv[1]).getroot()
def local(t):
  return t.split('}',1)[-1] if '}' in t else t
for c in list(elem):
  if local(c.tag)=='version' and c.text:
    print(c.text.strip()); break
PY
)"
if [[ "$app_after" == "1.5.0-SNAPSHOT" ]]; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌ (app=$app_after)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: parent bump does not rewrite reporting plugin version ... "
mkdir -p "$APPLY_FIXTURE/application/reportmod"
cat > "$APPLY_FIXTURE/application/reportmod/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>application</artifactId>
    <version>1.5.0-SNAPSHOT</version>
  </parent>
  <artifactId>reportmod</artifactId>
  <reporting>
    <plugins>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-project-info-reports-plugin</artifactId>
        <version>1.5.0-SNAPSHOT</version>
      </plugin>
    </plugins>
  </reporting>
</project>
EOF
bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 1.6.0-SNAPSHOT >/dev/null
rep_ver="$(python3 - "$APPLY_FIXTURE/application/reportmod/pom.xml" <<'PY'
import re, sys
text = open(sys.argv[1], encoding="utf-8").read()
# last version in file should remain the reporting plugin pin
vers = re.findall(r"<version>\s*([^<]+)\s*</version>", text, re.I)
print(vers[-1].strip() if vers else "")
PY
)"
parent_now="$(python3 - "$APPLY_FIXTURE/application/reportmod/pom.xml" <<'PY'
import re, sys
text = open(sys.argv[1], encoding="utf-8").read()
m = re.search(r"<parent\b[^>]*>.*?</parent>", text, re.I | re.S)
print(re.search(r"<version>\s*([^<]+)\s*</version>", m.group(0), re.I).group(1).strip())
PY
)"
if [[ "$parent_now" == "1.6.0-SNAPSHOT" && "$rep_ver" == "1.5.0-SNAPSHOT" ]]; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌ (parent=$parent_now reporting=$rep_ver)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: consistency fails on unparseable POM ... "
mkdir -p "$APPLY_FIXTURE/plugins/broken"
cat > "$APPLY_FIXTURE/plugins/broken/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.6.0-SNAPSHOT</version>
  </parent>
  <artifactId>broken</artifactId>
  <version>9.9.9-SNAPSHOT</version>
  <unclosed>
</project>
EOF
if bash "$CONSISTENCY_SCRIPT" --root "$APPLY_FIXTURE" >/dev/null 2>&1; then
  echo "❌ (expected failure)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
else
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
fi
rm -rf "$APPLY_FIXTURE/plugins/broken"

echo -n "Testing: consistency ignores commented hard-coded deps ... "
cat > "$APPLY_FIXTURE/plugins/arte/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.6.0-SNAPSHOT</version>
  </parent>
  <artifactId>arte</artifactId>
  <version>1.6.0-SNAPSHOT</version>
  <dependencies>
    <!--
    <dependency>
      <groupId>com.dabi.habitv</groupId>
      <artifactId>api</artifactId>
      <version>1.2.0-SNAPSHOT</version>
    </dependency>
    -->
  </dependencies>
</project>
EOF
if bash "$CONSISTENCY_SCRIPT" --root "$APPLY_FIXTURE" >/dev/null 2>&1; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: parent bump finds version after spaced self-closing tag ... "
cat > "$APPLY_FIXTURE/application/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.6.0-SNAPSHOT</version>
  </parent>
  <artifactId>application</artifactId>
  <properties />
  <version>1.6.0-SNAPSHOT</version>
</project>
EOF
bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 1.7.0-SNAPSHOT >/dev/null
app_sc="$(python3 - "$APPLY_FIXTURE/application/pom.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
elem = ET.parse(sys.argv[1]).getroot()
def local(t):
  return t.split('}',1)[-1] if '}' in t else t
for c in list(elem):
  if local(c.tag)=='version' and c.text:
    print(c.text.strip()); break
PY
)"
if [[ "$app_sc" == "1.7.0-SNAPSHOT" ]]; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌ (app=$app_sc)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: parent bump finds version after attributed self-closing tag ... "
cat > "$APPLY_FIXTURE/application/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.7.0-SNAPSHOT</version>
  </parent>
  <artifactId>application</artifactId>
  <foo bar="http://example.test/x" />
  <version>1.7.0-SNAPSHOT</version>
</project>
EOF
bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 1.8.0-SNAPSHOT >/dev/null
app_attr="$(python3 - "$APPLY_FIXTURE/application/pom.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
elem = ET.parse(sys.argv[1]).getroot()
def local(t):
  return t.split('}',1)[-1] if '}' in t else t
for c in list(elem):
  if local(c.tag)=='version' and c.text:
    print(c.text.strip()); break
PY
)"
if [[ "$app_attr" == "1.8.0-SNAPSHOT" ]]; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌ (app=$app_attr)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: parent bump finds version after CDATA with markup ... "
cat > "$APPLY_FIXTURE/application/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.8.0-SNAPSHOT</version>
  </parent>
  <artifactId>application</artifactId>
  <description><![CDATA[Use <br> for a line break.]]></description>
  <version>1.8.0-SNAPSHOT</version>
</project>
EOF
bash "$APPLY_SCRIPT" --root "$APPLY_FIXTURE" --to 1.9.0-SNAPSHOT >/dev/null
app_cd="$(python3 - "$APPLY_FIXTURE/application/pom.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
elem = ET.parse(sys.argv[1]).getroot()
def local(t):
  return t.split('}',1)[-1] if '}' in t else t
for c in list(elem):
  if local(c.tag)=='version' and c.text:
    print(c.text.strip()); break
PY
)"
if [[ "$app_cd" == "1.9.0-SNAPSHOT" ]]; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌ (app=$app_cd)"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo -n "Testing: consistency ignores CDATA hard-coded deps ... "
cat > "$APPLY_FIXTURE/plugins/arte/pom.xml" <<'EOF'
<project>
  <parent>
    <groupId>com.dabi.habitv</groupId>
    <artifactId>parent</artifactId>
    <version>1.9.0-SNAPSHOT</version>
  </parent>
  <artifactId>arte</artifactId>
  <version>1.9.0-SNAPSHOT</version>
  <dependencies>
    <description><![CDATA[
    <dependency>
      <groupId>com.dabi.habitv</groupId>
      <artifactId>api</artifactId>
      <version>1.2.0-SNAPSHOT</version>
    </dependency>
    ]]></description>
  </dependencies>
</project>
EOF
if bash "$CONSISTENCY_SCRIPT" --root "$APPLY_FIXTURE" >/dev/null 2>&1; then
  echo "✅"
  TESTS_PASSED=$((TESTS_PASSED + 1))
else
  echo "❌"
  TESTS_FAILED=$((TESTS_FAILED + 1))
fi

echo ""
echo "=== Test Summary ==="
echo "Passed: $TESTS_PASSED"
echo "Failed: $TESTS_FAILED"
echo ""

if [[ $TESTS_FAILED -eq 0 ]]; then
    echo "✅ All tests passed!"
    exit 0
else
    echo "❌ Some tests failed"
    exit 1
fi
