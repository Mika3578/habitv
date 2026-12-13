# Development

Authoritative Java, Maven, run, and CI notes. Other docs should link here
instead of restating compiler flags.

## Java baseline (current vs target)

Verified against: root `pom.xml` `maven-compiler-plugin` (`<source>1.8</source>`
`<target>1.8</target>`), no `maven.compiler.release`, no toolchains file,
required jobs in `.github/workflows/ci-maven.yml` (`java-version: "8"`,
Liberica `jdk+fx`), `.github/workflows/build.yml` (Temurin 8),
`.github/workflows/codeql.yml` (Liberica 8 `jdk+fx`). GUI modules still
use JavaFX 2.x / `jfxrt` on Java 8. Out-of-reactor
`habiTv-linux` / `habiTv-windows` pin `maven.compiler.source/target` 1.8
and `${jdk.home}`.

| | |
|--|--|
| **Current build / runtime baseline** | **Java 8** bytecode and required CI |
| **Active modernization program** | **Java 21** + OpenJFX + `jpackage`, then yt-dlp UX, provider purge, build hygiene — [`modernization.md`](modernization.md) |
| **Next runtime target** | **Java 25** (after 21 soaks) |
| `maven.compiler.release` | unset |

Required `develop` checks are `validate-java8`,
`deterministic-tests-java8`, `compile-and-package-java8`,
`dependency-review`. Jobs `compatibility-java17` / `21` (and 11/25 on
schedule or `workflow_dispatch`) are **diagnostic** (`continue-on-error`). Do not call them
supported runtimes.

Do not introduce Java 9+ language or APIs until a dedicated migration
changes the compiler and required CI.

GUI work needs a **JavaFX-capable JDK 8** (Liberica Full 8 or Zulu 8 with
FX). Plain Temurin 8 often has no JavaFX. JDK 11+ may compile via
`javafx-openjfx-compile`; that is not a runtime migration.

Prerequisites: JDK 8, Maven 3.6+, Git.
Default reactor: **35** modules. Out of reactor:
`application/habiTv-linux`, `application/habiTv-windows`.
`build/static-repo-publisher` is profile-only.

## Commands

```bash
mvn -B -ntp -DskipTests validate
mvn -B -ntp -DskipTests compile
mvn -B -ntp -DskipTests -pl "!application/trayView,!application/habiTv" package
mvn -B -ntp -pl <module> -am test
```

Default Surefire excludes live `*PluginManagerTest` and
`MessageReceiverTest`. Enable live provider tests only with
`-Plive-provider-tests`.

Console fat JAR:
`application/consoleView/target/consoleView-4.1.0-SNAPSHOT-all.jar`
(copy or rename to `habitv.jar` if you want the commands below).

## Run (console)

Copy the fat JAR and the plugin JARs you need into a runtime directory
with a `plugins/` folder. Place `configuration.xml` next to the JAR.

Unix `<cmdProcessor>`: `/bin/sh -c #CMD#`.
Windows: `cmd.exe /c #CMD#`.

```bash
java -jar habitv.jar -lp
java -jar habitv.jar "https://www.youtube.com/watch?v=jNQXAC9IVRw"
```

Disable plugin-JAR update checks: `-Dhabitv.update.enabled=false`.
Tool plugins may still run their own binary updater after that.
Update base (HTTPS):
`https://mika3578.github.io/habitv-repo/repository/`.

Local publish to a `habitv-repo` checkout uses Maven profiles
`static-repo-deploy` / `static-repo-publish` (`file://` only). Staging
path: `habitv.static.repo.path` (default
`${user.home}/dev/habitv-repo/repository`). Scripts live in
`scripts/static-repo/`; PowerShell wrappers expect `HABITV_REPO_DIR` to
point at the local `habitv-repo` checkout. This is maintainer publish
only — runtime clients still use the HTTPS URL above.

## Versioning

Parent SNAPSHOT on `develop` is stable between releases. Ordinary PRs
do not bump it. **Validate Version Bump Consistency**
(`.github/workflows/validate-versions.yml`) verifies reactor
consistency and plugin override rules; it does not require a SemVer
bump against the PR base.

| Family | Policy |
|--------|--------|
| Parent, `fwk/*`, `application/*`, `plugin-tester`, aggregators | Shared parent SNAPSHOT; raise at release with `scripts/apply-parent-version-bump.sh` (aligned module project versions only; never flattens plugin overrides) |
| Distributable `plugins/<id>` with override | Independent SNAPSHOT; raise only for user-visible provider/tool changes via `scripts/apply-plugin-version-bump.sh`; publish JAR to the update repository |
| Plugin internal deps on `api` / `framework` / `plugin-tester` | `${project.parent.version}` or omit |

Release checklist (parent):

```bash
bash scripts/apply-parent-version-bump.sh --type fix   # or --to X.Y.Z-SNAPSHOT
bash scripts/apply-parent-version-bump.sh --to <ver> --check
bash scripts/validate-version-consistency.sh
```

Release checklist (single plugin):

```bash
bash scripts/apply-plugin-version-bump.sh --plugin <id> --to X.Y.Z-SNAPSHOT
bash scripts/validate-version-consistency.sh
# then package that module and republish scripts/static-repo/
```

Later options (not required now): Maven `${revision}` + flatten, or
release-please — see [`modernization.md`](modernization.md) phase g.
Contributor detail: [`CONTRIBUTING.md`](../CONTRIBUTING.md).

## CI

Workflow: `.github/workflows/ci-maven.yml`. Java version policy is in
the section above.

Ruleset JSON payloads (admin): `docs/github-rulesets/`.

### Required vs diagnostic checks

| Kind | GitHub context / job | Notes |
|------|----------------------|--------|
| Required (stable aggregates) | `validate`, `deterministic-tests`, `compile-and-package` | Fixed names; each `needs` the current baseline worker |
| Required (transition workers) | `validate-java8`, `deterministic-tests-java8`, `compile-and-package-java8` | Keep until ruleset drops them after the Java 21 baseline lands |
| Required (other) | `dependency-review`, `Validate Version Bump Consistency` | Unchanged |
| Aggregate (optional ruleset) | `habitv-ci-gate` | Rollup of the three stable aggregates |
| Diagnostic | `compatibility-java17`, `compatibility-java21`, … | `continue-on-error`; not a supported runtime |
| Diagnostic | `validate-macos`, `full-test-suite` | Signal only |
| Organization | Snyk, optional review bots | Policy outside the repo; Dependabot JAXB majors via dedicated PRs |

Ruleset transition (add/remove order, merge-ref / strict up-to-date notes):
see the Project store runbook `internal/generic-checks-migration-runbook.md`.
For the **initial** stable-aggregate adoption, do not import
`protect-develop.json` until the workflow that defines those aggregates is
already on `develop` (see Merge checklist). Later ruleset updates whose
required contexts already exist keep the normal import-before-merge step.

### Sourcery reviews

Root `.sourcery.yaml` only documents the legacy GitHub-bot
`github.ignore_labels` opt-out (`sourcery-ignore`). PR summary, reviewer
guide, tips/commands comments, and comment volume (Quiet / Balanced /
Verbose) are dashboard Review Settings, not YAML keys — see
https://docs.sourcery.ai/reviews/configure/ and
[`github-rulesets/README.md`](github-rulesets/README.md).

### Merge checklist

1. Rebase the PR branch onto `origin/develop` (linear history).
2. Wait for required CI contexts to pass (including `dependency-review`).
3. When `docs/github-rulesets/protect-develop.json` changes:
   - **Initial adoption of new required check names:** squash-merge the
     workflow that produces those contexts under the **existing** live
     ruleset first; import the dual/updated JSON only after the new
     contexts have appeared on `develop`.
   - **Later updates** whose required contexts already exist on `develop`:
     import the JSON into GitHub **Rulesets** (Settings → Rules →
     `protect-develop`) before squash-merge.
4. Squash-merge into `develop` when checks and review policy are satisfied.

## Editor (Cursor / VS Code)

Shared workspace files live under `.vscode/` (`settings.json`,
`extensions.json`, `java-formatter.xml`, `java.prefs`) plus a root
`.editorconfig`.

- Install the workspace recommended extensions when prompted.
- Keep the project compile runtime on **JDK 8** (set
  `java.configuration.runtimes` in your **user** settings to your local
  JavaFX-capable JDK 8). Do **not** set `java.jdt.ls.java.home` to JDK 8:
  the Java extension embeds a newer JRE for the language server.
- After POM changes, use **Java: Reload Projects** if the Problems view
  looks stale.

### Cursor shell hook (branch policy)

Project hook `.cursor/hooks/before-shell-branch-policy.sh` guards
`git commit`, `git push`, and `gh pr create` against non-canonical branch
names (see [git-workflow](../.agents/skills/git-workflow/SKILL.md)).

- Run publish commands **directly** from the repository worktree; do not
  chain `cd ... && git push` or `cd ... && git commit` unless the `cd`
  target is the same directory Cursor already uses for that worktree.
- If the hook denies a publish, fix the branch or command; do not bypass
  with GitHub API writes.
- `HABITV_SKIP_BRANCH_HOOK=1` is for local debug or emergency only.
- Offline checks: `scripts/test-branch-policy-hook.sh` (also run via
  `scripts/validate-agent-policy.*`).
- On Windows, `hooks.json` must invoke the script via non-interactive
  `bash --noprofile --norc` (not a bare `.sh` path) to avoid Git Bash popup
  windows.

## Agent instructions

| Layer | Role |
|-------|------|
| Cursor **User Rules** (global) | Context-economy habits shared across repos — not duplicated here |
| [`AGENTS.md`](../AGENTS.md) | Short project constitution (Java 8, providers, routing) |
| `.cursor/rules/*.mdc` | File-scoped conventions (Java, JavaFX, tests); thin always-on pointers |
| [`.agents/skills/`](../.agents/skills/) | On-demand procedures (PR, bug, modernization, git text, …) |
| `.cursor/skills/*/SKILL.md` | Thin stubs that point at `.agents/skills/` (required by policy checks) |
| `docs/` | Technical reference; URLs/tool flags belong here, not long source comments |
| Tool adapters (`.continue/`, `.github/copilot-instructions.md`, `.cursor/CLOUD.md`) | Thin; point to `AGENTS.md` |
| `scripts/validate-agent-policy.*` + CI `agent-policy` | Deterministic policy layout checks |
| `docs/github-rulesets/` | Branch protection payloads (hard enforcement) |

Pull request orchestration lives in
[`.agents/skills/pr-review/SKILL.md`](../.agents/skills/pr-review/SKILL.md)
(not in the always-loaded `AGENTS.md` body).
Live snapshots: `scripts/pr-gh-snapshot.sh` / `.ps1`.

**Other agents:** Claude Code, Gemini CLI, Jules, Junie, Cline, Roo, Windsurf,
Devin, and similar tools should read root `AGENTS.md` when supported. Portable
skills live under `.agents/skills/`. **Aider:** pass `AGENTS.md` explicitly
(for example `aider --read AGENTS.md`) rather than maintaining a separate
`.aider.conf.yml` in the repository.

**Cursor Cloud Agents — branch prefix:** In the Cursor Dashboard, open
[Cloud Agents defaults](https://cursor.com/dashboard/cloud-agents#my-defaults)
(or **Cursor Settings → Cloud Agents** in the desktop app). The **branch prefix**
is a single static string (empty falls back to `cursor/`). It cannot select
`feat/` vs `fix/` per task and does not read `AGENTS.md` before the platform
creates the initial branch. Do not set the prefix to one task type (for example
all `feat/`) to mimic HabiTV policy. For canonical `<type>/<scope>` branches,
use the strict workflow in
[`.agents/skills/git-workflow/SKILL.md`](../.agents/skills/git-workflow/SKILL.md)
(API with `workOnCurrentBranch` and a pre-created `startingRef`, or recovery
before first push). Optional helper:
[`scripts/launch-cloud-agent-strict.ps1`](../scripts/launch-cloud-agent-strict.ps1)
(`CURSOR_API_KEY` from local secrets only).

**GitHub enforcement gaps (documented):** `docs/github-rulesets/protect-develop.json`
sets `dismiss_stale_reviews_on_push` to `false`; prefer `true` in the hosted
ruleset so approvals of an older diff do not remain valid after new commits
(see [`github-rulesets/README.md`](github-rulesets/README.md)). Adding
`agent-policy` and `agent-policy (windows)` to required status checks is
recommended after agent-policy CI is stable on `develop`.

## Workflow

See [`../CONTRIBUTING.md`](../CONTRIBUTING.md) and
[public-git-text](../.agents/skills/public-git-text/SKILL.md).
Do not bypass branch protection or required checks.
