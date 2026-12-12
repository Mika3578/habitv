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
  if ! grep -qF "Agent-owned reviewer triggering" "$pr_review_skill"; then
    fail "pr-review skill must document agent-owned reviewer triggering"
  fi
  if ! grep -qF "@coderabbitai full review" "$pr_review_skill"; then
    fail "pr-review skill must require @coderabbitai full review before Ready"
  fi
  if ! grep -qF "/q review" "$pr_review_skill"; then
    fail "pr-review skill must document Amazon Q /q review on a stabilized HEAD"
  fi
  if ! grep -qF "Do not request Copilot before Ready" "$pr_review_skill"; then
    fail "pr-review skill must keep Copilot final-only after Ready"
  fi
  if ! grep -qF "must not independently post" "$pr_review_skill"; then
    fail "pr-review skill must keep single-writer reviewer-request rule"
  fi
  if ! grep -qF "merge-develop" "$pr_review_skill"; then
    fail "pr-review skill must document merge-develop merge authorization"
  fi
fi

if [[ ! -f .coderabbit.yaml ]]; then
  fail "missing .coderabbit.yaml"
else
  yaml_child_block() {
    local file="$1"
    local key="$2"
    awk -v key="$key" '
      $0 ~ "^  " key ":" { p = 1; next }
      p && /^  [^[:space:]]/ { exit }
      p { print }
    ' "$file"
  }
  yaml_nested_block() {
    local key="$1"
    awk -v key="$key" '
      $0 ~ "^    " key ":" { p = 1; next }
      p && /^    [^[:space:]]/ { exit }
      p { print }
    '
  }
  cr=".coderabbit.yaml"
  if ! grep -qE '^[[:space:]]*profile:[[:space:]]*assertive[[:space:]]*$' "$cr"; then
    fail ".coderabbit.yaml must set profile: assertive"
  fi
  if ! grep -qE '^[[:space:]]*request_changes_workflow:[[:space:]]*false[[:space:]]*$' "$cr"; then
    fail ".coderabbit.yaml must set request_changes_workflow: false"
  fi
  auto_review="$(yaml_child_block "$cr" auto_review)"
  if ! printf '%s\n' "$auto_review" | grep -qE '^[[:space:]]*enabled:[[:space:]]*true[[:space:]]*$'; then
    fail ".coderabbit.yaml must set auto_review.enabled: true"
  fi
  if ! printf '%s\n' "$auto_review" | grep -qE '^[[:space:]]*drafts:[[:space:]]*true[[:space:]]*$'; then
    fail ".coderabbit.yaml must set auto_review.drafts: true"
  fi
  if ! printf '%s\n' "$auto_review" | grep -qE '^[[:space:]]*auto_incremental_review:[[:space:]]*true[[:space:]]*$'; then
    fail ".coderabbit.yaml must set auto_review.auto_incremental_review: true"
  fi
  finishing="$(yaml_child_block "$cr" finishing_touches)"
  for feat in autofix fix_ci resolve_merge_conflict; do
    feat_block="$(printf '%s\n' "$finishing" | yaml_nested_block "$feat")"
    if ! printf '%s\n' "$feat_block" | grep -qE '^[[:space:]]*enabled:[[:space:]]*false[[:space:]]*$'; then
      fail ".coderabbit.yaml must disable finishing_touches.${feat}"
    fi
  done
fi

if [[ ! -f .github/workflows/maintainer-merge-gate.yml ]]; then
  fail "missing maintainer-merge-gate workflow"
fi

for script in scripts/validate-pr-public-body.sh scripts/validate-pr-public-body.ps1 \
  scripts/pr-gh-snapshot.sh scripts/pr-gh-snapshot.ps1 \
  scripts/pr-classify-review-sources.sh scripts/pr-classify-review-sources.ps1; do
  if [[ ! -f "$script" ]]; then
    fail "missing PR orchestration script: $script"
  fi
done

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
