# HabiTV Agent Instructions

Canonical policy for coding agents (Cursor, Claude Code, Codex).
`CLAUDE.md` and `.cursor/` adapters stay thin and reference this file only.
Human guide: [`CONTRIBUTING.md`](CONTRIBUTING.md).

## Repository & Architecture

- **Repo**: `Mika3578/habitv` | **Integration branch**: `develop`.
- **Layout**: Maven multi-module reactor (`fwk/`, `application/`, `plugins/`).
- **Baseline**: **Java 21** + OpenJFX + `jpackage`. **Next target**: **Java 25** (dedicated migration PR only — never bump outside it).
- **Modernization order** ([`docs/modernization.md`](docs/modernization.md)): packaging/release (Java 21) → yt-dlp/download polish → provider hygiene → Maven/CI tooling → selective provider restoration.
- **Isolation**: Keep provider/downloader/exporter changes inside `plugins/*` (contracts in `fwk/api`, helpers in `fwk/framework`). Do **not** modify `application/core` if a plugin can own the change.
- **External tools**: Delegate extraction/fetching to configured binaries (`yt-dlp`, `ffmpeg`, `curl`, `aria2c`) via dedicated wrappers; never hard-code machine paths.

## Java & Validation

- Match parent POM Java **21**; handle network/parsing errors explicitly (no swallowed exceptions).
- Before finishing any code change, run `mvn -B -ntp -pl <module> -am -DskipTests test-compile` (or full `test-compile` / `validate` per [`docs/development.md`](docs/development.md)).

## Local Workspace & Handoff (`_local/`)

- All runtime runs, generated XML (`configuration.xml`, `grabconfig.xml`), binaries, and test media **must** stay in `_local/test_env/` (gitignored). Never write outputs to `application/core/`, `plugins/**/bin/`, or repo root.
- **Before a task**: Read `_local/03_suivi_dev.md` (and `docs/architecture.md` or `docs/providers.md` when relevant).
- **After a task**: Update `_local/03_suivi_dev.md` (check off items, refresh `[done/total - XX%]`, update active plugin status, add a dated entry to **Handoff Journal**). Keep only the **5 most recent** sessions; archive older ones to `_local/99_archives_sessions.md`.

## Hard Constraints

- **Git & PRs**: Never commit directly to `develop`, `main`, or `master`. Target `develop` for PRs. Use short, generic **English** for all committed code, comments, docs, and git text.
- **Security & Scope**: Public, user-authorized workflows only ([`docs/providers.md`](docs/providers.md)). Never commit secrets, tokens, or machine paths. Never re-enable legacy hosts (`dabiboo.free.fr`, `ftpperso.free.fr`). Never delete user media/configs outside `_local/`.
- **Testing**: Prefer offline fixtures in-repo; run live provider tests only with `-Plive-provider-tests`.

## Routing (Load on Demand)

| Topic | Reference |
| :--- | :--- |
| Build, Maven, CI | [`docs/development.md`](docs/development.md) |
| Architecture & Contracts | [`docs/architecture.md`](docs/architecture.md) |
| Providers & Scope | [`docs/providers.md`](docs/providers.md) + [provider-diagnostics](.agents/skills/provider-diagnostics/SKILL.md) |
| Modernization | [`docs/modernization.md`](docs/modernization.md) + [modernization-step](.agents/skills/modernization-step/SKILL.md) |
| Git & Branching | [git-workflow](.agents/skills/git-workflow/SKILL.md) |
| Public Git Text | [public-git-text](.agents/skills/public-git-text/SKILL.md) |
| Validation Gate | [code-change-verification](.agents/skills/code-change-verification/SKILL.md) |
| Bug Investigation | [investigate-bug](.agents/skills/investigate-bug/SKILL.md) |
| PR Review / Fix | [pr-review](.agents/skills/pr-review/SKILL.md) / [fix-pr](.agents/skills/fix-pr/SKILL.md) |
| Local Ideas & Handoff | `_local/01_vision_et_idees.md`, `_local/03_suivi_dev.md` (gitignored) |
