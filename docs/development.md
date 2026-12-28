# Development

Authoritative Java, Maven, run, and CI notes. Other docs should link here
instead of restating compiler flags.

## Java baseline (current vs target)

Verified against: root `pom.xml` `maven-compiler-plugin`
(`<release>${maven.compiler.release}</release>` with `maven.compiler.release`
`21`), OpenJFX `${openjfx.version}` in dependency management, required jobs in
`.github/workflows/ci-maven.yml` (`java-version: "21"`, Temurin),
`.github/workflows/codeql.yml` (Temurin 21). GUI modules use OpenJFX Maven
dependencies on Java 21. Packaging modules `habiTv-linux` / `habiTv-windows` are
in the `application` reactor.

| | |
|--|--|
| **Current build / runtime baseline** | **Java 21** bytecode and required CI |
| **Next runtime target** | **Java 25** (after 21 soaks) — [`modernization.md`](modernization.md) |
| `maven.compiler.release` | `21` |

Required `develop` checks are `validate-java21`,
`deterministic-tests-java21`, `compile-and-package-java21`,
`dependency-review`. Jobs `compatibility-java*` (and broader sweeps on
schedule or `workflow_dispatch`) are **diagnostic** (`continue-on-error`).
JDKs below 21 cannot compile the reactor (`--release 21`).

Prerequisites: JDK 21, Maven 3.9+, Git.
Default reactor includes Linux and Windows packaging modules.
`build/static-repo-publisher` is profile-only.

## Commands

```bash
mvn -B -ntp -DskipTests validate
mvn -B -ntp -DskipTests compile
mvn -B -ntp -DskipTests package
mvn -B -ntp -pl <module> -am test
```

Default Surefire excludes live `*PluginManagerTest` and
`MessageReceiverTest`. Enable live provider tests only with
`-Plive-provider-tests`.

Mail tests skip connections unless a disposable test mailbox is configured.
Set `HABITV_TEST_IMAP_HOST`, `HABITV_TEST_IMAP_USER` and
`HABITV_TEST_IMAP_PASSWORD` for IMAP. For POP3 use `HABITV_TEST_POP3_HOST`,
`HABITV_TEST_POP3_PORT`, `HABITV_TEST_POP3_USER` and `HABITV_TEST_POP3_PASSWORD`.
Keep these values outside the repository. Use a DNS name matching the TLS
certificate. Never use a personal inbox for these tests.
The plugin listing check skips settings containing commas or equals signs
because the category format uses these delimiters. Direct receiver checks
still use the supplied values unchanged.

Console fat JAR:
`application/consoleView/target/consoleView-*-SNAPSHOT-all.jar`
(copy or rename to `habitv.jar` if you want the commands below).

Console Docker image (headless, JRE 21). The image ships
`configuration.xml` beside the JAR so local mode uses `/app` and
`/app/plugins`. The image disables plugin JAR updates. Tool plugins can
still check for binary updates. CI runs both commands without networking.
The build context excludes local agent data and Git metadata.

```bash
docker build -t habitv-console .
docker run --rm habitv-console -lp
plugin_dir="$(mktemp -d)"
docker build --target smoke-plugin --output "type=local,dest=$plugin_dir" .
docker run --rm --network none -v "$plugin_dir:/app/plugins:ro" habitv-console -lp
```

Native installers (opt-in profiles):
`mvn -B -ntp -P linux-jpackage package` or
`mvn -B -ntp -P windows-jpackage package`.

## Run (GUI)

The GUI fat JAR (`application/habiTv/target/habiTv-*-SNAPSHOT.jar`) does not
shade OpenJFX. Copy runtime dependencies and the platform OpenJFX JARs
(`javafx-*-linux.jar` or `javafx-*-win.jar`) into a `javafx/` directory, put
the remaining JARs beside the GUI JAR, then launch:

```bash
java -p javafx --add-modules javafx.controls,javafx.fxml,javafx.graphics,javafx.base \
  -cp 'habiTv-4.3.3-SNAPSHOT.jar:…' com.dabi.habitv.HabitvLauncher
```

`mvn -B -ntp -pl application/trayView javafx:run` is an alternative during
development. Native installers from `-P linux-jpackage` / `-P windows-jpackage`
use the same module-path layout (`$APPDIR/javafx`) via `jpackage`.
The Linux profile keeps a regular copy of each JDK notice under
`lib/runtime/legal/<module>/` because Debian packaging can omit duplicate links.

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
`https://mika3578.github.io/habitv-repo/runtime/4.3/`.

Stage a runtime update in a fresh directory. Copy the reviewed plugin
JARs at the relative paths in the manifest, tool archives, `plugins.txt`
and `habitv-update-manifest.properties` to the matching runtime directory.
Check every digest and verify the framework line against the embedded POM
before publication. Keep the existing Maven repository and earlier runtime
directories intact. Test the published URL with the matching client.

Local publish to a `habitv-repo` checkout uses Maven profiles
`static-repo-deploy` / `static-repo-publish` (`file://` only). Staging
path: `habitv.static.repo.path` (default
`${user.home}/dev/habitv-repo/repository`). Scripts live in
`scripts/static-repo/`; PowerShell wrappers expect `HABITV_REPO_DIR` to
point at the local `habitv-repo` checkout. This is maintainer publish
only — runtime clients still use the HTTPS URL above.

The PowerShell publisher checks each retained tool ZIP against the prior
manifest, including skipped tools, old versions and paths named `latest`. To stage
a changed tool, use a fresh directory, check the executable and publish
under a new path. Both generators expect a single ZIP named
`<tool>.zip` per tool version. A conflicting archive stops publication before metadata
is rewritten. Discard incomplete staging directories after a failure.
The Python fallback and PowerShell with `-SkipToolDownloads` are metadata-only
modes. They compute new checksums without comparing prior digests. Use them
only with independently reviewed files.

Before publication, run the validator from the repository root with the
staging directory as its argument.

- Linux and macOS use `python3 scripts/static-repo/validate_manifest_freshness.py <staging-root>`.
- Windows uses `py -3 scripts/static-repo/validate_manifest_freshness.py <staging-root>`.

The validator checks the newest JAR in each listed version directory and
compares every listed JAR and tool ZIP to its required SHA-256 digest.
It rejects empty manifests. A matching digest confirms consistency with the
manifest. Verify artifact provenance separately before generating metadata.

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
| Required (stable aggregates) | `validate`, `deterministic-tests`, `compile-and-package` | Fixed names; each `needs` the current baseline worker (`*-java21`) |
| Required (baseline workers) | `validate-java21`, `deterministic-tests-java21`, `compile-and-package-java21` | Must pass before merge to `develop` |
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

Merges to protected branches, ruleset imports, secrets, and security-sensitive
Actions settings require explicit maintainer authorization. Agents can
prepare Draft PRs and validate changes. See
[`modernization.md`](modernization.md#agent-autonomy-boundaries).

## Editor (Cursor / VS Code)

Shared workspace files live under `.vscode/` (`settings.json`,
`extensions.json`, `java-formatter.xml`, `java.prefs`) plus a root
`.editorconfig`.

- Install the workspace recommended extensions when prompted.
- Keep the project compile runtime on **JDK 21** (set
  `java.configuration.runtimes` in your **user** settings to your local
  JDK 21).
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
| [`AGENTS.md`](../AGENTS.md) | Project constitution (Java 21, architecture, handoff, routing) |
| [`CLAUDE.md`](../CLAUDE.md) | Claude Code entry; contents are `@AGENTS.md` only |
| `.cursor/rules/*.mdc` | Always-on `habitv-core.mdc` and `public-git-text.mdc`, plus scoped Java, JavaFX and test rules |
| [`.agents/skills/`](../.agents/skills/) | On-demand procedures (PR, bug, modernization, git text, …) |
| `.cursor/skills/*/SKILL.md` | Thin stubs that point at `.agents/skills/` (required by policy checks) |
| `docs/` | Technical reference; URLs/tool flags belong here, not long source comments |
| Tool adapters (`.github/copilot-instructions.md`, `.cursor/CLOUD.md`) | Thin; point to `AGENTS.md` |
| `scripts/validate-agent-policy.*` + CI `agent-policy` | Deterministic policy layout checks |
| `docs/github-rulesets/` | Branch protection payloads (hard enforcement) |

Pull request orchestration lives in
[`.agents/skills/pr-review/SKILL.md`](../.agents/skills/pr-review/SKILL.md)
(not in the always-loaded `AGENTS.md` body).
Live snapshots: `scripts/pr-gh-snapshot.sh` / `.ps1`.

**Other agents:** Claude Code loads root `CLAUDE.md` (`@AGENTS.md` only). Codex /
Gemini CLI / Jules / Junie / Cline / Roo / Windsurf / Devin and similar tools
should read root `AGENTS.md` when supported. Portable skills live under
`.agents/skills/`. **Aider:** pass `AGENTS.md` explicitly (for example
`aider --read AGENTS.md`) rather than maintaining a separate `.aider.conf.yml`
in the repository. Maintainer-local notes: `_local/` (gitignored; English).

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
