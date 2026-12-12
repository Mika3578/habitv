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

## Validation

Java baseline and build details: [`docs/development.md`](docs/development.md).
Current merge baseline: Java 8. Active program: Java 21 + OpenJFX + packaging
first, then yt-dlp and provider cleanup — see
[`docs/modernization.md`](docs/modernization.md).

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

Plugins inherit the parent version unless a **user-visible** change
requires an override:

- downloader/parser behavior
- user-facing endpoint or channel slug
- user-facing configuration

Do not bump for fixtures, CI, docs, or internal-only refactors.
Inside an overridden plugin, depend on `api` / `framework` /
`plugin-tester` with `${project.parent.version}` (or omit the version
when dependencyManagement supplies it). Never hard-code those versions.

When the parent version changes at release, keep each plugin override
as-is unless that plugin itself needs a user-visible bump. Plugin JARs
ship and update separately via the HTTPS update repository: at plugin
release time, raise only that module’s override, build its JAR, and
republish the update site (`scripts/static-repo/`).

## Out of scope unless explicitly requested

Reactor topology changes, Java baseline bump, JavaFX migration, JAXB
Jakarta move, provider rewrites, runtime updater URL changes.

Never commit secrets, tokens, credentials, or generated binaries.

Code comments: English, concise; explain non-obvious *why*.

## License

No `LICENSE` file is present. Treat sources as proprietary until the
maintainer adds one.
