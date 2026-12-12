#!/usr/bin/env bash
# Deterministic checks for repository agent-policy layout.
# Usage: scripts/validate-agent-policy.sh
# Exit 0 when valid, 1 on failure.
# Requires Bash 4+ (associative arrays, read -d '', ${var:-} defaults).

set -euo pipefail

if [[ "${BASH_VERSINFO[0]}" -lt 4 ]]; then
  echo "agent-policy: Bash 4+ required (found ${BASH_VERSION})"
  exit 1
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

failures=0
fail() {
  echo "agent-policy: $1"
  failures=$((failures + 1))
}

ADAPTER_MAX_BYTES=8192
SKILL_DESC_MAX=500

if [[ ! -f AGENTS.md ]]; then
  fail "missing root AGENTS.md"
fi

while IFS= read -r f; do
  case "$f" in
    ./AGENTS.md | AGENTS.md) ;;
    *) fail "unexpected nested AGENTS.md: $f" ;;
  esac
done < <(find . -name AGENTS.md -not -path './.git/*' -not -path './agent_space/*')

for banned in CLAUDE.md GEMINI.md .cursorrules .windsurfrules; do
  if [[ -f "$banned" ]]; then
    size=$(wc -c <"$banned")
    if [[ "$size" -gt 200 ]]; then
      fail "competing substantive file present: $banned ($size bytes)"
    fi
  fi
done

check_adapter() {
  local path="$1"
  [[ -f "$path" ]] || return 0
  local size
  size=$(wc -c <"$path")
  if [[ "$size" -gt "$ADAPTER_MAX_BYTES" ]]; then
    fail "adapter too large ($size bytes): $path"
  fi
  if ! grep -q 'AGENTS.md' "$path"; then
    fail "adapter must reference AGENTS.md: $path"
  fi
}

if [[ -d .continue/rules ]]; then
  while IFS= read -r -d '' rule; do
    base=$(basename "$rule")
    if [[ "$base" != "00-habitv.md" ]]; then
      fail "unexpected Continue rule (use 00-habitv.md only): $rule"
    fi
  done < <(find .continue/rules -maxdepth 1 -name '*.md' -print0 2>/dev/null)
fi

check_adapter .continue/rules/00-habitv.md
check_adapter .github/copilot-instructions.md
check_adapter .cursor/CLOUD.md

check_thin_public_git_cursor_rule() {
  local path=".cursor/rules/public-git-text.mdc"
  if [[ ! -f "$path" ]]; then
    fail "missing thin Cursor rule: $path"
    return
  fi
  if ! grep -qE '\.agents/skills/public-git-text' "$path"; then
    fail "public-git-text Cursor rule must reference portable skill: $path"
  fi
  local body
  body="$(awk 'BEGIN { n = 0; show = 0 } /^---$/ { n++; if (n >= 2) { show = 1 }; next } show { print }' "$path")"
  if printf '%s\n' "$body" | grep -qE '^[[:space:]]*- '; then
    fail "thin Cursor rule must not duplicate policy bullets: $path"
  fi
}
check_thin_public_git_cursor_rule

if [[ ! -f .cursor/hooks.json ]]; then
  fail "missing .cursor/hooks.json"
elif [[ ! -f .cursor/hooks/before-shell-branch-policy.sh ]]; then
  fail "missing branch policy hook script"
elif ! grep -qE '"command"[[:space:]]*:[[:space:]]*"[^"]*before-shell-branch-policy\.sh"' .cursor/hooks.json; then
  fail ".cursor/hooks.json must register before-shell-branch-policy hook command"
fi

if [[ -f .agents/skills/git-workflow/SKILL.md ]]; then
  if ! grep -q 'workOnCurrentBranch' .agents/skills/git-workflow/SKILL.md; then
    fail "git-workflow skill must document Cloud workOnCurrentBranch workflow"
  fi
fi

if [[ -d .cursor/skills ]]; then
  while IFS= read -r -d '' skill; do
    rel="${skill#./}"
    if ! grep -qE '\.agents/skills/' "$skill"; then
      fail "Cursor skill must point to .agents/skills/: $rel"
    fi
  done < <(find .cursor/skills -name 'SKILL.md' -print0 2>/dev/null)
fi

required_skills=(
  public-git-text
  git-workflow
  code-change-verification
  provider-diagnostics
  pr-review
)

if [[ ! -d .agents/skills ]]; then
  fail "missing .agents/skills directory"
else
  skill_count=0
  while IFS= read -r -d '' _; do
    skill_count=$((skill_count + 1))
  done < <(find .agents/skills -name 'SKILL.md' -print0 2>/dev/null)
  if [[ "$skill_count" -eq 0 ]]; then
    fail "no SKILL.md files under .agents/skills"
  fi
  for req in "${required_skills[@]}"; do
    if [[ ! -f ".agents/skills/$req/SKILL.md" ]]; then
      fail "missing required skill: .agents/skills/$req/SKILL.md"
    fi
  done
fi

if [[ -d .agents/skills ]]; then
  declare -A skill_names=()
  while IFS= read -r -d '' skill; do
    rel="${skill#./}"
    metadata="$(awk 'NR == 1 && $0 ~ /^---[[:space:]]*$/ { frontmatter = 1; next }
      frontmatter && $0 ~ /^---[[:space:]]*$/ { closed = 1; exit }
      frontmatter { print }
      END { if (!frontmatter || !closed) exit 1 }' "$skill" 2>/dev/null)" || metadata=""
    if [[ -z "$metadata" ]]; then
      fail "skill missing YAML frontmatter: $rel"
      continue
    fi
    name=$(printf '%s\n' "$metadata" | sed -n 's/^name:[[:space:]]*//p' | head -1)
    # Collect folded/literal or single-line description values.
    desc=$(printf '%s\n' "$metadata" | awk '
      BEGIN { grabbing = 0 }
      /^description:[[:space:]]*[>|][-+]?[[:space:]]*$/ { grabbing = 1; next }
      /^description:[[:space:]]*/ {
        sub(/^description:[[:space:]]*/, "")
        print
        exit
      }
      grabbing && /^[A-Za-z0-9_-]+:/ { exit }
      grabbing { print }
    ')
    desc=$(printf '%s' "$desc" | tr '\n' ' ' | sed 's/[[:space:]]\{1,\}/ /g; s/^[[:space:]]*//; s/[[:space:]]*$//')
    if [[ -z "$name" ]]; then
      fail "empty skill name: $rel"
      continue
    fi
    if [[ -z "$desc" ]]; then
      fail "empty skill description: $rel"
      continue
    fi
    if [[ "${#desc}" -gt "$SKILL_DESC_MAX" ]]; then
      fail "skill description too long (${#desc} chars): $rel"
      continue
    fi
    if [[ -n "${skill_names[$name]:-}" ]]; then
      fail "duplicate skill name '$name': ${skill_names[$name]} and $rel"
      continue
    fi
    skill_names[$name]="$rel"
  done < <(find .agents/skills -name 'SKILL.md' -print0 2>/dev/null)
fi

require_phrase() {
  local file="$1"
  local phrase="$2"
  if ! grep -qF "$phrase" "$file"; then
    fail "$file missing required phrase: $phrase"
  fi
}

pr_review_skill=".agents/skills/pr-review/SKILL.md"
if [[ ! -f "$pr_review_skill" ]]; then
  fail "missing pr-review skill: $pr_review_skill"
else
  require_phrase "$pr_review_skill" "Keep every pull request in **Draft**"
  require_phrase "$pr_review_skill" "current PR HEAD"
  require_phrase "$pr_review_skill" "explicitly confirms success in the current conversation"
  require_phrase "$pr_review_skill" "Do not resolve unanswered"
  require_phrase "$pr_review_skill" "Live GitHub PR state is authoritative"
  require_phrase "$pr_review_skill" "only the PR orchestrator"
  if ! grep -qF "REVIEW_HEAD" "$pr_review_skill"; then
    fail "pr-review skill must document HEAD-bound review rounds"
  fi
  if ! grep -qF "validate-pr-public-body" "$pr_review_skill"; then
    fail "pr-review skill must reference validate-pr-public-body scripts"
  fi
  if ! grep -qF "validate-pr-public-git-text" "$pr_review_skill"; then
    fail "pr-review skill must reference validate-pr-public-git-text Ready gate"
  fi
  if ! grep -qF "READY_GATE" "$pr_review_skill"; then
    fail "pr-review skill must document READY_GATE orchestration"
  fi
  if ! grep -qF "BLOCKING" "$pr_review_skill"; then
    fail "pr-review skill must document finding classification"
  fi
  if ! grep -qF "Single-writer" "$pr_review_skill"; then
    fail "pr-review skill must document single-writer rule"
  fi
  if ! grep -qF "pr-gh-snapshot" "$pr_review_skill"; then
    fail "pr-review skill must reference pr-gh-snapshot scripts"
  fi
  if ! grep -qF "APPROVAL_ONLY" "$pr_review_skill"; then
    fail "pr-review skill must distinguish approval-only reviews"
  fi
  if ! grep -qF "execution_state" "$pr_review_skill"; then
    fail "pr-review skill must document review execution state"
  fi
fi

for script in scripts/validate-pr-public-body.sh scripts/validate-pr-public-body.ps1 \
  scripts/validate-pr-public-git-text.sh scripts/validate-pr-public-git-text.ps1 \
  scripts/pr-gh-snapshot.sh scripts/pr-gh-snapshot.ps1 \
  scripts/pr-classify-review-sources.sh scripts/pr-classify-review-sources.ps1; do
  if [[ ! -f "$script" ]]; then
    fail "missing PR orchestration script: $script"
  fi
done

if [[ ! -f .githooks/commit-msg ]]; then
  fail "missing local commit-msg hook: .githooks/commit-msg"
fi

public_git_skill=".agents/skills/public-git-text/SKILL.md"
if [[ ! -f "$public_git_skill" ]]; then
  fail "missing public-git-text skill: $public_git_skill"
elif ! grep -qF "validate-pr-public-git-text" "$public_git_skill"; then
  fail "public-git-text skill must reference validate-pr-public-git-text"
elif ! grep -qF "core.hooksPath .githooks" "$public_git_skill"; then
  fail "public-git-text skill must document core.hooksPath .githooks"
fi

if [[ ! -f scripts/test-branch-policy-hook.sh ]]; then
  fail "missing branch policy hook test script"
elif ! bash scripts/test-branch-policy-hook.sh; then
  fail "branch policy hook tests failed"
fi

if [[ "$failures" -gt 0 ]]; then
  echo "agent-policy: FAILED ($failures check(s))"
  exit 1
fi

echo "agent-policy: OK"
exit 0
