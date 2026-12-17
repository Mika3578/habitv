#!/usr/bin/env bash
# Ready-gate helper for public git text (title, commit subjects, PR body).
# Format and template structure only — no forbidden-word lists.
#
# Usage:
#   scripts/validate-pr-public-git-text.sh --title "fix(novo19): add local helper" \
#     --body-file body.md --commits-file subjects.txt
#   PR_TITLE=... PR_BODY=... PR_COMMIT_SUBJECTS=$'line1\nline2' scripts/validate-pr-public-git-text.sh
#   scripts/validate-pr-public-git-text.sh --pr 314 --repo Mika3578/habitv
#
# Exit 0 if OK, 1 if Ready should be blocked.

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VALIDATE_COMMIT="$ROOT/scripts/validate-conventional-commit.sh"

TITLE="${PR_TITLE:-}"
BODY="${PR_BODY:-}"
COMMITS="${PR_COMMIT_SUBJECTS:-}"
PR_NUMBER=""
REPO=""

usage() {
  sed -n '2,14p' "$0" | sed 's/^# \{0,1\}//'
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --title) TITLE="${2:-}"; shift 2 ;;
    --body-file) BODY="$(cat "${2:-}")"; shift 2 ;;
    --commits-file) COMMITS="$(cat "${2:-}")"; shift 2 ;;
    --pr) PR_NUMBER="${2:-}"; shift 2 ;;
    --repo) REPO="${2:-}"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown argument: $1" >&2; usage >&2; exit 1 ;;
  esac
done

if [[ -n "$PR_NUMBER" ]]; then
  if ! command -v gh >/dev/null 2>&1; then
    echo "gh is required for --pr mode"
    exit 1
  fi
  repo_args=()
  if [[ -n "$REPO" ]]; then
    repo_args=(--repo "$REPO")
  fi
  TITLE="$(gh pr view "$PR_NUMBER" "${repo_args[@]}" --json title --jq .title)"
  BODY="$(gh pr view "$PR_NUMBER" "${repo_args[@]}" --json body --jq .body)"
  COMMITS="$(gh pr view "$PR_NUMBER" "${repo_args[@]}" --json commits --jq '.commits[].messageHeadline')"
fi

fail() {
  echo "pr-public-git-text: FAIL: $*"
  exit 1
}

ok() {
  echo "pr-public-git-text: $*"
}

[[ -n "$TITLE" ]] || fail "missing PR title"
[[ -n "$BODY" ]] || fail "missing PR body"
[[ -n "$COMMITS" ]] || fail "missing commit subjects"

# Strip common third-party appendices before template checks (tolerated noise).
BODY_CORE="$BODY"
BODY_CORE="$(printf '%s\n' "$BODY_CORE" | sed -E '/<!-- This is an auto-generated description by cubic/,$d')"
BODY_CORE="$(printf '%s\n' "$BODY_CORE" | sed -E '/^## Summary by cubic/,$d')"
BODY_CORE="$(printf '%s\n' "$BODY_CORE" | sed -E '/^## Summary by Sourcery/,$d')"
BODY_CORE="$(printf '%s\n' "$BODY_CORE" | sed -E '/^## Summary by Cursor/,$d')"

require_heading() {
  local heading="$1"
  if ! printf '%s\n' "$BODY_CORE" | grep -qE "^## ${heading}[[:space:]]*$"; then
    fail "PR body missing required heading: ## ${heading}"
  fi
}

require_heading "Summary"
require_heading "Scope"
require_heading "Changes"
require_heading "Validation"

if ! awk '
  BEGIN { in_val=0; found=0 }
  /^## Validation[[:space:]]*$/ { in_val=1; next }
  /^## / { if (in_val) exit }
  in_val && /`[^`]+`/ { found=1 }
  END { exit(found ? 0 : 1) }
' <<<"$BODY_CORE"; then
  fail "Validation section must include at least one command in backticks"
fi

if ! bash "$VALIDATE_COMMIT" "$TITLE" >/dev/null; then
  echo "PR title:"
  bash "$VALIDATE_COMMIT" "$TITLE" || true
  fail "PR title is not a valid Conventional Commit subject"
fi
ok "title OK"

while IFS= read -r subject; do
  [[ -z "$subject" ]] && continue
  if ! bash "$VALIDATE_COMMIT" "$subject" >/dev/null; then
    echo "Commit subject:"
    bash "$VALIDATE_COMMIT" "$subject" || true
    fail "commit subject is not a valid Conventional Commit subject: $subject"
  fi
done <<<"$COMMITS"
ok "commit subjects OK"
ok "body template sections OK"
ok "PASS"
exit 0
