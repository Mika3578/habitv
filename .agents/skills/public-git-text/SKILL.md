---
name: public-git-text
description: >-
  Writes short generic git branches, commit subjects, and GitHub pull request
  titles and bodies. Use when creating or renaming a branch, writing a commit,
  opening or editing a pull request, or drafting a PR title, body, or review
  comment.
---

# Public git text

Language and commit policy: [`AGENTS.md`](../../../AGENTS.md).
This skill is the **formatting procedure** only (load when publishing git/PR text).

## Procedure

1. Apply this skill before any branch, commit, or PR text.
2. Fill [`.github/pull_request_template.md`](../../../.github/pull_request_template.md)
   for PR bodies.
3. Record validation as the exact command and honest result (no log dumps).
4. **Review comments:** one or two short sentences; fix or reject with
   evidence. Do not restate the diff or narrate runtime/provider behavior.
5. On an existing PR whose head is a platform `cursor/...` branch: keep
   title/body generic; do not rename the PR head on GitHub (closes the PR).
6. Keep wording **implementation-neutral**. Agents must not add AI/tool footers
   or automatic summaries. Third-party appended blocks are tolerated and
   do not block Ready or merge. Do not publish negated topic checklists.

## Branches

Format: `<type>/<short-scope>` kebab-case. Types: `feat`, `fix`, `docs`,
`test`, `refactor`, `chore`, `ci`. Scope = module or topic only. No tool
prefixes (`cursor/`, `claude/`, `ai/`, …). No diagnostic suffixes.

Name correctly at creation. Do not rename an open PR head on GitHub.

| Avoid | Use |
|-------|-----|
| `cursor/lemanbleu-replay-1a2e` | `feat/lemanbleu` |
| `fix/clubic-shorts-listing` | `fix/clubic` |
| `fix/download-daemon-resilience` | `fix/background-daemon` |

Platform-prefixed recovery: [git-workflow](../git-workflow/SKILL.md).

## PR titles and commits

Conventional Commits, required scope, imperative, ≤ 72 characters. Scope
is lowercase kebab-case (`lemanbleu`, `rtbf-auvio`), not Maven camelCase.

| Avoid | Use |
|-------|-----|
| `feat(tf1plus): add replay provider` | `feat(tf1plus): add provider` |
| `fix(6play): diagnose obsolete SPA listing and access limits` | `fix(6play): diagnose listing` |

**PR bodies:** template sections only; Summary/Changes/Notes generic;
Validation = command + result. No strategy or access-model sections.
