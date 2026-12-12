# Cloud Agent overlay

Cloud and Background Agents read this after [`AGENTS.md`](../AGENTS.md).
Local IDE chat ignores it.

## Branch name (platform)

Cloud harnesses may assign a platform branch before repository policy runs.
Do **not** rename an open PR head on GitHub (GitHub closes the PR).

New Cloud tasks and branch recovery:
[`.agents/skills/git-workflow/SKILL.md`](../.agents/skills/git-workflow/SKILL.md)
(Cloud Agents section). Dashboard branch prefix is static; see
[`docs/development.md`](../docs/development.md).

## Public git text

Procedure: [`.agents/skills/public-git-text/SKILL.md`](../.agents/skills/public-git-text/SKILL.md).
Fill [`.github/pull_request_template.md`](../.github/pull_request_template.md).

## Modernization program

JDK 21 + OpenJFX + packaging is the first platform priority; do not park the
Java 21 migration vehicle indefinitely. Durable order:
[`docs/modernization.md`](../docs/modernization.md) and [`AGENTS.md`](../AGENTS.md).

## Pull request review feedback

Cloud Agents working a same-repository PR load
[pr-review](../.agents/skills/pr-review/SKILL.md) (not the full `AGENTS.md`
procedure). Load policy from `origin/develop` when the task is event-driven
triage. Never merge, never enable GitHub auto-merge, and never approve the
`merge-develop` environment. Mark Ready only when the conversation
explicitly authorizes it.
