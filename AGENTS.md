# HabiTV Agent Instructions

Canonical **project** policy for coding agents. Humans:
[`CONTRIBUTING.md`](CONTRIBUTING.md). Build/architecture:
[`docs/development.md`](docs/development.md),
[`docs/architecture.md`](docs/architecture.md).

Context-economy habits belong in Cursor **User Rules** (global). Do not
duplicate them here.

Portable procedures: [`.agents/skills/`](.agents/skills/). Cursor file
rules: [`.cursor/rules/`](.cursor/rules/). Adapter overview:
[`docs/development.md`](docs/development.md#agent-instructions).

## Repository

Maven multi-module replay app (`fwk/`, `application/`, `plugins/`).
Remote: `Mika3578/habitv`. Integration branch: `develop`.

Build/runtime baseline: **Java 21** + OpenJFX + `jpackage` (this branch;
`develop` after #237). **Next target:** **Java 25**. Module-scoped migrations
only — one concern per task.

**Modernization program order** (see [`docs/modernization.md`](docs/modernization.md)):
JDK 21 + OpenJFX + packaging → yt-dlp download UX → retire obsolete provider
scrapers → Maven/CI hygiene tooling → selective provider restoration. Finish
in-flight CI/correctness PRs on the current baseline without blocking the
platform track.

## Hard constraints

- Stay on **Java 21** for this baseline; do not bump to **25** outside a
  dedicated migration PR.
- Personal-use download scope and provider rules: [`docs/providers.md`](docs/providers.md).
- Prefer offline fixtures; live tests only with `-Plive-provider-tests`.
- No secrets, tokens, credentials, or machine paths in git. Scratch:
  `agent_space/` (gitignored).
- Do not re-enable legacy hosts (`dabiboo.free.fr`, `ftpperso.free.fr`).
- Do not delete user media files, indexes, or configs.
- English, short, generic **public git text** — procedure:
  [`.agents/skills/public-git-text/SKILL.md`](.agents/skills/public-git-text/SKILL.md).
- Never work directly on `develop` / `main` / `master`. Branching:
  [`.agents/skills/git-workflow/SKILL.md`](.agents/skills/git-workflow/SKILL.md).
- PRs: base `develop`, repo `Mika3578/habitv`. Lifecycle/orchestration:
  [`.agents/skills/pr-review/SKILL.md`](.agents/skills/pr-review/SKILL.md)
  (load only for PR work).
- Default validate: `mvn -B -ntp -DskipTests validate`. Targeted:
  `mvn -B -ntp -pl <module> -am test`. Docs-only: `git diff --check`.
- Tool adapters (`.cursor/`, `.continue/`, `.github/copilot-instructions.md`)
  stay thin and point here. No nested `AGENTS.md` / competing constitutions.

## Routing

| Topic | Where |
|-------|--------|
| Java / Maven / CI | [`docs/development.md`](docs/development.md) |
| Providers | [`docs/providers.md`](docs/providers.md) |
| Modernization | [`docs/modernization.md`](docs/modernization.md) + [modernization-step](.agents/skills/modernization-step/SKILL.md) |
| Public git text | [public-git-text](.agents/skills/public-git-text/SKILL.md) |
| Branch / worktree | [git-workflow](.agents/skills/git-workflow/SKILL.md) |
| Validation gate | [code-change-verification](.agents/skills/code-change-verification/SKILL.md) |
| Provider diagnostics | [provider-diagnostics](.agents/skills/provider-diagnostics/SKILL.md) |
| PR orchestration | [pr-review](.agents/skills/pr-review/SKILL.md) |
| Bug investigation | [investigate-bug](.agents/skills/investigate-bug/SKILL.md) |
| Single-PR fix | [fix-pr](.agents/skills/fix-pr/SKILL.md) |
