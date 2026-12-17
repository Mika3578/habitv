# GitHub rulesets (admin payloads)

JSON under this directory documents the intended `protect-develop.json`
ruleset for the `develop` branch only. Apply changes in the GitHub UI or
Rulesets API; files here are not applied automatically.

## Stable CI contexts (transition)

`protect-develop.json` lists **both** the legacy `*-java8` worker contexts
and the stable aggregates `validate`, `deterministic-tests`,
`compile-and-package`. Import that dual list only **after** the workflow
that defines the aggregates is on `develop`. Exact add/remove order,
rollback, and post-#237 cleanup: Project store
`internal/generic-checks-migration-runbook.md`. Agents must not change
the live GitHub ruleset.

## `protect-develop.json` — recommended follow-ups

After agent-policy CI is stable on `develop`, consider adding required
status checks (exact context names from a green PR):

- `agent-policy`
- `agent-policy (windows)`

Recommended pull-request rule adjustments (verify current GitHub semantics
before enabling):

| Setting | Current payload | Recommended |
|---------|-----------------|-------------|
| `required_review_thread_resolution` | `true` | keep `true` |
| `dismiss_stale_reviews_on_push` | `false` | `true` |
| `require_last_push_approval` | `false` | keep `false` unless a second approval gate is desired |
| `review_on_push` (Copilot) | `false` | optional; enable with draft review when each push should get Copilot |
| `review_draft_pull_requests` (Copilot) | `false` | set `true` together with `review_on_push` if Draft PRs should be reviewed |

`review_on_push` alone does not cover Draft PRs while
`review_draft_pull_requests` remains `false`; enable both when that is desired.

## External PR description tools

Third-party PR description footers are tolerated (not a CI or Ready gate).
Optional: disable Sourcery **Enable pull request summary** in the dashboard
to reduce noise. cubic: no in-repo `cubic.yaml`; use the cubic dashboard if
needed.

Agent Ready gate for title, commit subjects, and template body structure:
[`scripts/validate-pr-public-git-text.sh`](../../scripts/validate-pr-public-git-text.sh)
(format only; no forbidden-word lists). Local clones may enable
`git config core.hooksPath .githooks` for commit-msg checks.

## Merge queue (deferred)

GitHub merge queues can reduce integration friction when many provider PRs
land in parallel. Enabling a queue is **out of scope for agent-rules PRs**;
workflows would need `merge_group` event support and a dedicated governance
change. Document only until a maintainer adopts it.
