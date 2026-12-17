# Contributing to HabiTV

HabiTV is in a controlled modernization. Keep changes small and reviewable.

Agents: follow [`AGENTS.md`](AGENTS.md). Humans: this file.

## Branches

| Branch | Role |
|--------|------|
| `develop` | Integration line (protected) |
| `master` | Stable baseline (protected) |
| `fix/*`, `feat/*`, `docs/*`, `test/*`, `ci/*`, `chore/*`, `refactor/*` | Work branches |

Format: `<type>/<short-scope>` (English kebab-case). No AI/tool prefixes
(`cursor/`, `claude/`, `ai/`, `codex/`).

Public git text stays short and generic. Module or topic as scope is
fine (lowercase kebab-case). Detail stays in the diff. Canonical
wording: [public-git-text skill](.agents/skills/public-git-text/SKILL.md).

PR titles use Conventional Commits.

Target **`Mika3578/habitv`** → **`develop`**. Linear history on work
branches (rebase, no merge commits).

Before merging, follow the **Merge checklist** in
[`docs/development.md`](docs/development.md) (required CI, ruleset sync).

```
<type>(<scope>): <subject>
```

Required scope, imperative subject, ≤ 72 characters.

Allowed types: `feat`, `fix`, `refactor`, `perf`, `docs`, `test`,
`chore`, `ci`, `build`, `style`, `revert`.

### Local commit hook

Enable once per clone so commits are checked locally:

```bash
git config core.hooksPath .githooks
```

The hook runs `scripts/validate-conventional-commit.sh` (format and
length only). Agents also run
`scripts/validate-pr-public-git-text.sh` before marking a PR Ready.

To reduce third-party PR description noise, disable Sourcery / cubic
auto-summaries in their dashboards (see
[`docs/github-rulesets/README.md`](docs/github-rulesets/README.md)).

## Validation

Java baseline and build details: [`docs/development.md`](docs/development.md).
Current compiler/CI on this branch: **Java 21**. Next runtime target: **Java 25**
(see [`docs/modernization.md`](docs/modernization.md)).

| Change | Minimum |
|--------|---------|
| Docs only | `git diff --check` |
| Code / POM / workflow | `mvn -B -ntp -DskipTests validate` plus targeted module tests when relevant |

Record the command and result in the PR body (not a full log). Live
provider tests are opt-in (`-Plive-provider-tests`), not default CI.

## Parent / application versioning

`develop` stays on the current parent SNAPSHOT between releases. Do
**not** bump the parent on ordinary product PRs. Raise the version
deliberately at **release time**.

| Family | Modules | Version on `develop` |
|--------|---------|----------------------|
| Parent | root `pom.xml` | Shared SNAPSHOT (source of truth) |
| Framework | `fwk/api`, `fwk/framework`, `fwk` | Aligned with parent |
| Application | `application`, `core`, `consoleView`, `trayView`, `habiTv`, … | Aligned with parent |
| Aggregators / helpers | `plugins/pom.xml`, `plugin-tester`, build publishers | Aligned with parent |
| Provider / tool plugins | most `plugins/<id>` | Own override SNAPSHOT when set; else inherit parent |

CI **Validate Version Bump Consistency** checks that every child
`<parent><version>` matches the root, that non-plugin modules stay
aligned, and that plugin overrides follow the rules below. It does
**not** require a SemVer bump relative to the PR base. A PR that
already carries a parent bump still passes when the tree is consistent.

### Release-time parent bump

```bash
# From Conventional Commit type (feat → minor, fix → patch, …):
bash scripts/apply-parent-version-bump.sh --type feat
# Or set an explicit next SNAPSHOT:
bash scripts/apply-parent-version-bump.sh --to 4.4.0-SNAPSHOT
bash scripts/apply-parent-version-bump.sh --to 4.4.0-SNAPSHOT --check
bash scripts/validate-version-consistency.sh
```

`calculate-version-bump.sh` remains available for release planning.
Follow-ups (not in this change): Maven `${revision}` + flatten, or
release-please — see `docs/modernization.md` phase g and
`docs/development.md`.

## Plugin versioning

Distributable provider/utility plugins keep **independent artifact
versions**. Ordinary product PRs may leave both the parent SNAPSHOT and
plugin overrides unchanged.

Bump a plugin only for a **user-visible** change:

- downloader/parser behavior
- user-facing endpoint or channel slug
- user-facing configuration

Do not bump for fixtures, CI, docs, or internal-only refactors.
Inside an overridden plugin, depend on `api` / `framework` /
`plugin-tester` with `${project.parent.version}` (or omit the version
when dependencyManagement supplies it). Never hard-code those versions.

Parent release bumps must never flatten plugin overrides. Aligned
modules (`fwk/api`, `fwk/framework`, `application`, `plugin-tester`)
move with the parent; each `plugins/<id>` override stays until that
plugin is released on its own cycle.

### Release-time plugin bump

```bash
bash scripts/apply-plugin-version-bump.sh --plugin arte --to 4.1.5-SNAPSHOT
# Optional Conventional Commit planning:
bash scripts/apply-plugin-version-bump.sh --plugin youtube --type fix
bash scripts/validate-version-consistency.sh
# Build the module JAR, then republish the update repository
# (scripts/static-repo/). Never overwrite a published non-SNAPSHOT
# coordinate; tests may pass --staging-dir to assert that guard.
```

## Out of scope unless explicitly requested

Reactor topology changes, Java baseline bump, JavaFX migration, JAXB
Jakarta move, provider rewrites, runtime updater URL changes.

Never commit secrets, tokens, credentials, or generated binaries.

Code comments: English, concise; explain non-obvious *why*.

## License

No `LICENSE` file is present. Treat sources as proprietary until the
maintainer adds one.
