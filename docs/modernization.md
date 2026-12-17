# Modernization

Durable direction, current tooling inventory, and a phased roadmap. Actionable
work lives in GitHub issues and PRs; this page records the chosen order and the
reasoning behind each tooling decision. Sources consulted through December 2026
are listed at the bottom.

## Snapshot (2026-12-17)

| Item | State |
|------|--------|
| Merge baseline on `develop` | **Java 21** + OpenJFX ([#237](https://github.com/Mika3578/habitv/pull/237) **merged**) |
| JAXB Jakarta (`jakarta.xml.bind` 3.x) | **Merged** [#306](https://github.com/Mika3578/habitv/pull/306) |
| yt-dlp core UX / tool hardening | Issues [#167](https://github.com/Mika3578/habitv/issues/167), [#160](https://github.com/Mika3578/habitv/issues/160), [#169](https://github.com/Mika3578/habitv/issues/169), [#170](https://github.com/Mika3578/habitv/issues/170), [#256](https://github.com/Mika3578/habitv/issues/256) **closed**; [#296](https://github.com/Mika3578/habitv/pull/296), [#301](https://github.com/Mika3578/habitv/pull/301) merged |
| Provider graceful-degradation umbrella | **Closed** [#175](https://github.com/Mika3578/habitv/issues/175) |
| SBOM + OSV / CI gate / SemVer | Merged [#312](https://github.com/Mika3578/habitv/pull/312), [#262](https://github.com/Mika3578/habitv/pull/262), [#253](https://github.com/Mika3578/habitv/pull/253) |
| Linux / Windows jpackage CI | **Draft** [#319](https://github.com/Mika3578/habitv/pull/319), [#352](https://github.com/Mika3578/habitv/pull/352) |
| Update-manifest SHA-256 | Open [#310](https://github.com/Mika3578/habitv/pull/310) (feeds [#342](https://github.com/Mika3578/habitv/issues/342)) |
| Release / installer verification | Open [#339](https://github.com/Mika3578/habitv/issues/339)–[#344](https://github.com/Mika3578/habitv/issues/344), [#341](https://github.com/Mika3578/habitv/issues/341) |
| Download queue / refresh serialize | Open [#318](https://github.com/Mika3578/habitv/pull/318); media follow-ups Draft [#345](https://github.com/Mika3578/habitv/pull/345), [#346](https://github.com/Mika3578/habitv/pull/346) |
| Quality helper setting | **Draft** [#317](https://github.com/Mika3578/habitv/pull/317) |
| Next runtime target | **Java 25** after 21 soaks |

## Current direction (modernization program)

Ordered migration: **JAXB Jakarta** and **Java 21 + OpenJFX** are on
`develop` ([#306](https://github.com/Mika3578/habitv/pull/306),
[#237](https://github.com/Mika3578/habitv/pull/237)). Active platform work is
**packaging, update-site, and release gates**.

1. **Platform — packaging after Java 21**
   Runtime baseline is `release 21` with OpenJFX and packagers in the reactor.
   Confirm ruleset / required-check import matches
   `docs/github-rulesets/protect-develop.json` (maintainer). Leave Jakarta 4.x
   Dependabot majors for separate review. Next: land **jpackage** CI Drafts
   [#319](https://github.com/Mika3578/habitv/pull/319) (Linux) and
   [#352](https://github.com/Mika3578/habitv/pull/352) (Windows), then clean-host
   installer checks ([#339](https://github.com/Mika3578/habitv/issues/339),
   [#340](https://github.com/Mika3578/habitv/issues/340)) and RC gate
   ([#344](https://github.com/Mika3578/habitv/issues/344)). Legacy packager
   decision [#173](https://github.com/Mika3578/habitv/issues/173) is closed.
2. **yt-dlp download UX** — core path, mux, and execution-hardening issues are
   closed ([#167](https://github.com/Mika3578/habitv/issues/167),
   [#160](https://github.com/Mika3578/habitv/issues/160),
   [#169](https://github.com/Mika3578/habitv/issues/169),
   [#170](https://github.com/Mika3578/habitv/issues/170)); structured options /
   mux suffix landed ([#296](https://github.com/Mika3578/habitv/pull/296),
   [#301](https://github.com/Mika3578/habitv/pull/301)). Remaining: quality
   helper Draft [#317](https://github.com/Mika3578/habitv/pull/317). One
   concern per PR.
3. **Download lifecycle correctness** — Open [#318](https://github.com/Mika3578/habitv/pull/318)
   covers refresh serialization and identity-keyed queue tasks. Follow-ups
   (existing media, temp cleanup, dedup) are Draft [#345](https://github.com/Mika3578/habitv/pull/345),
   [#346](https://github.com/Mika3578/habitv/pull/346) and issues
   [#336](https://github.com/Mika3578/habitv/issues/336),
   [#337](https://github.com/Mika3578/habitv/issues/337).
4. **Retire obsolete provider scrapers** — umbrella
   [#175](https://github.com/Mika3578/habitv/issues/175) **closed**. Keep
   parking diagnostic drafts; do not batch-restore.
5. **Build and CI hygiene** — Maven Wrapper, Enforcer, reproducible builds,
   Spotless, Scorecard, and release-please remain gaps; SBOM/OSV and the CI
   gate already landed ([#312](https://github.com/Mika3578/habitv/pull/312),
   [#262](https://github.com/Mika3578/habitv/pull/262)).
6. **Selective provider restoration** — offline fixtures first, one module per
   change, after packaging and update-site work stabilize
   ([#261](https://github.com/Mika3578/habitv/pull/261) merged).

Console fat JAR remains supported; GUI shipping uses OpenJFX + `jpackage`.
Compatibility jobs on other JDKs stay diagnostic; required `develop` checks
use the Java 21 workers and stable aggregates.

## Scope

Personal-use recording of content the user can access with their own
accounts. Provider access paths are maintainer decisions documented per
provider ([providers.md](providers.md)). Nothing identifying the user goes
into git: credentials, device files, and personal configuration stay local.

## Do not mix into random PRs

Java baseline bump (for example 21 → 25), further JAXB majors (4.x),
reactor topology, updater URL changes, batch dependency majors, and
cross-OS jpackage CI. Run each as a dedicated single-concern migration
(it may span the modules that concern requires). Compatibility jobs on
non-baseline JDKs stay diagnostic (`continue-on-error`); required merge
gates are the Java 21 workers and stable aggregates.

## Agent autonomy (boundaries)

Agents may open Draft PRs, run offline validation, and iterate on CI for
single-concern tasks (platform follow-ups, yt-dlp argv fixtures, lifecycle
fixes, hygiene tooling). Keep **human-gated**: merges to protected branches,
GitHub ruleset / merge-queue changes, secrets and signing keys, Actions
permission or token-scope changes, and publishing signed installers or the
update site (`habitv-repo`). Prefer Dependabot (already curated) over adding
Renovate; add `merge_group` workflow triggers before enabling a merge queue.
Release automation (for example release-please) may be configured by agents,
but Release PR merges stay maintainer-only.

## Tooling already in place (do not duplicate)

| Concern | Status | Where |
|---------|--------|-------|
| Required Java 21 CI: validate, deterministic test subset, package | Present | [`ci-maven.yml`](../.github/workflows/ci-maven.yml) |
| Compatibility matrix / other JDK sweeps, macOS + Windows validate | Present (diagnostic) | `ci-maven.yml`, `build.yml` |
| Maven dependency cache in CI | Present (`setup-java` `cache: maven` in the shared JDK action) | [`.github/actions/setup-build-jdk`](../.github/actions/setup-build-jdk/action.yml) |
| Static analysis | CodeQL + SonarCloud + Snyk | `codeql.yml`, SonarCloud, Snyk checks |
| SBOM + OSV scan | Diagnostic: aggregate CycloneDX SBOM (artifact) scanned by OSV-Scanner, SARIF to code scanning; weekly and on `develop` POM changes | [`sbom.yml`](../.github/workflows/sbom.yml) |
| Dependency review on PRs | `actions/dependency-review-action`, fails on high severity | `dependency-review.yml` |
| Dependency updates | Dependabot: Maven weekly (grouped minor/patch, Jakarta-namespace majors ignored) + grouped GitHub Actions | [`dependabot.yml`](../.github/dependabot.yml) |
| Conventional Commits + reactor version consistency | CI validated | `validate-versions.yml` (parent bump at release, not per PR) |
| Agent policy layout checks | `agent-policy`, `agent-policy (windows)` | `agent-policy.yml` |
| Branch protection | squash only, linear history, review-thread resolution, CodeQL and code-quality gates, no bypass actors | [`github-rulesets/`](github-rulesets/README.md) |
| Editor formatting | `.editorconfig`, `.vscode/java-formatter.xml` (Eclipse formatter) | repository config |
| Changelog | Keep a Changelog `CHANGELOG.md` with an `Unreleased` section | `CHANGELOG.md` |
| Stale triage | weekly `actions/stale`, 45 days for PRs | `stale.yml` |

Everything else below is a gap relative to current (2025–2026) practice for
Java desktop Maven multi-module applications on an LTS baseline.

## Phased roadmap

**Program order (2026):** packaging after Java 21 (g + Drafts #319 / #352) →
update-site checksums and republish (#310 / #341 / #342) → remaining yt-dlp /
lifecycle polish (b) → provider restoration (f) → supply-chain and build
tooling gaps (c + d). Phase (a) backlog hygiene continues in parallel. Phase
(e) Java 21 vehicle is **merged**.

One concern per task and one module per change remain the standing rules.
Phases (a)–(g) below keep historical detail; execution follows the numbered
program in **Current direction**, not the old “JDK last” sequencing.

### Phase a — PR backlog hygiene

Goal: a short, live backlog where every open PR is either moving, waiting on
an explicit blocker, or closable. Rules for this phase:

- Never close or force-push another contributor's branch or PR; never rename
  an open PR head (GitHub closes it).
- Merge only on the documented gate: required checks green on the current
  HEAD, threads resolved, mergeable, and squash.
- Prefer finishing small PRs over starting new ones.

Dated snapshot only (2026-12-17). Live triage belongs in open GitHub issues
and PRs; do not treat this table as a second backlog. Recommendation per PR:

| PR | Topic | Recommendation |
|----|-------|----------------|
| [#237](https://github.com/Mika3578/habitv/pull/237) | Java 21 + OpenJFX | **Merged** — baseline on `develop` |
| [#286](https://github.com/Mika3578/habitv/pull/286) | queued-download restart guard | **Merged** (closes #256) |
| [#253](https://github.com/Mika3578/habitv/pull/253) | parent SemVer enforcement | **Merged** |
| [#261](https://github.com/Mika3578/habitv/pull/261) | yt-dlp priority docs | **Merged** |
| [#262](https://github.com/Mika3578/habitv/pull/262) | CI governance gate | **Merged** |
| [#306](https://github.com/Mika3578/habitv/pull/306) | JAXB Jakarta | **Merged** |
| [#312](https://github.com/Mika3578/habitv/pull/312) | CycloneDX SBOM + OSV | **Merged** (diagnostic) |
| [#310](https://github.com/Mika3578/habitv/pull/310) | update-manifest SHA-256 | Open; pairs with #342 / #341 |
| [#318](https://github.com/Mika3578/habitv/pull/318) | refresh serialize / TaskMgr keys | Open lifecycle; rebase as needed |
| [#319](https://github.com/Mika3578/habitv/pull/319) | Linux jpackage CI artifacts | Draft; restack on `develop` |
| [#352](https://github.com/Mika3578/habitv/pull/352) | Windows jpackage CI | Draft; restack on `develop` |
| [#317](https://github.com/Mika3578/habitv/pull/317) | quality helper setting | Draft; after packaging soak |
| [#345](https://github.com/Mika3578/habitv/pull/345), [#346](https://github.com/Mika3578/habitv/pull/346) | existing media / temp cleanup | Draft; single-concern lifecycle |
| [#224](https://github.com/Mika3578/habitv/pull/224), [#226](https://github.com/Mika3578/habitv/pull/226), [#227](https://github.com/Mika3578/habitv/pull/227), [#233](https://github.com/Mika3578/habitv/pull/233) | provider diagnostic drafts | Park for phase (f) |
| [#235](https://github.com/Mika3578/habitv/pull/235), [#269](https://github.com/Mika3578/habitv/pull/269) | UI extras | Low priority; finish or close later |
| [#271](https://github.com/Mika3578/habitv/pull/271) | review/merge policy split | Draft; finish when ready |
| Older hygiene / Dependabot / UI PRs | various | Prefer finishing small Ready PRs; close superseded drafts |

### Phase b — core download correctness

**Landed:** [#256](https://github.com/Mika3578/habitv/issues/256) via
[#286](https://github.com/Mika3578/habitv/pull/286);
[#167](https://github.com/Mika3578/habitv/issues/167),
[#160](https://github.com/Mika3578/habitv/issues/160),
[#245](https://github.com/Mika3578/habitv/issues/245) closed.

Remaining polish (one concern per PR):

1. Quality helper setting — Draft [#317](https://github.com/Mika3578/habitv/pull/317).
2. Lifecycle follow-ups — [#318](https://github.com/Mika3578/habitv/pull/318),
   Drafts [#345](https://github.com/Mika3578/habitv/pull/345) /
   [#346](https://github.com/Mika3578/habitv/pull/346), issues
   [#336](https://github.com/Mika3578/habitv/issues/336) /
   [#337](https://github.com/Mika3578/habitv/issues/337).

### Phase c — update and execution chain security

**Landed:** [#169](https://github.com/Mika3578/habitv/issues/169),
[#170](https://github.com/Mika3578/habitv/issues/170),
[#166](https://github.com/Mika3578/habitv/issues/166) closed as tracked
work; diagnostic SBOM + OSV ([#312](https://github.com/Mika3578/habitv/pull/312));
CI governance gate ([#262](https://github.com/Mika3578/habitv/pull/262)).

Still open / staged:

1. Publish and require SHA-256 in the update path — Open
   [#310](https://github.com/Mika3578/habitv/pull/310) and
   [#342](https://github.com/Mika3578/habitv/issues/342); then sync the
   distribution site ([#341](https://github.com/Mika3578/habitv/issues/341)).
2. Later signing steps (Ed25519/minisign, anti-downgrade) remain as documented
   practice after checksums fail closed in production.
3. [OSSF Scorecard](https://github.com/ossf/scorecard-action) workflow still
   missing: pin by commit SHA, `cache-mode: none`, `publish_results: true`
   (requires `id-token: write`), weekly schedule.

### Phase d — build tooling and quality gates

Adopt in this order; each item is a dedicated PR, and each stays diagnostic
first (non-required check) until it is green for a full cycle:

1. **Maven wrapper** — `mvn wrapper:wrapper` on Maven 3.9.x; commit
   `mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties`. Removes
   local-Maven-version drift for contributors and CI.
2. **Enforcer** — `maven-enforcer-plugin` in the parent POM:
   `requireJavaVersion`, `requireMavenVersion`,
   `reactorModuleConvergence`, `banDuplicatePomDependencyVersions`,
   `requireUpperBoundDeps` (start as warn, promote after triage).
3. **Reproducible builds** — set `project.build.outputTimestamp` in the
   parent POM; run `mvn artifact:check-buildplan` once to find non-reproducible
   plugin versions, upgrade them; verify with
   `mvn clean verify artifact:compare` in a scheduled job. This directly
   supports phase (g): identical artifacts make published checksums
   trustworthy.
4. **Formatter gate (Spotless)** — wire the existing Eclipse formatter
   configuration (`.vscode/java-formatter.xml`) into
   `spotless-maven-plugin` so IDE and build agree. Use `ratchetFrom` so only
   changed files are enforced and history stays blameable. Caveat: recent
   Spotless requires the Maven JVM to be 17+; required CI is already on
   Java 21. Run it in a dedicated CI job and via a local git hook; make it
   required when green on `develop`.
5. **Static analysis tiering** — the 2026 consensus is that the tools
   overlap little and tier well:
   - Checkstyle: style enforcement, cheap, run on PRs.
   - Error Prone: runs inside compilation; requires a JDK 11+ (17+
     recommended) compiler JVM — enable in the JDK 17/21 diagnostic jobs
     first, promote after the Java 21 move.
   - SpotBugs (+ FindSecBugs): bytecode-level bugs; verify phase on PRs,
     max effort nightly; gate on new findings only, keep a baseline.
   - PMD (with CPD): source-level smells and duplication; PR job.
   SonarCloud already provides a quality-gate view; these plugins add
   build-local gates Sonar cannot enforce per-diff.
6. **JaCoCo** — `prepare-agent` + `report` in the parent POM; per-module
   BUNDLE rule (start with measurement only, then set floors per module);
   aggregate report via a small aggregator module or `report-aggregate` with
   SonarCloud as the cross-module view (JaCoCo's `check` goal is
   single-module by design; cross-module thresholds need merged `.exec`
   files).
7. **JUnit 5** — import `junit-bom`, add `junit-jupiter` +
   `junit-vintage-engine` (transitional), write all new tests on Jupiter,
   convert module by module with the OpenRewrite `JUnit4to5Migration`
   recipe, then remove Vintage and `junit:junit`. Surefire is already 3.x.
8. **Dependency updates** — keep Dependabot (config is already curated and
   the Jakarta-major ignore is correct). Renovate would add dashboards and
   automerge, but introduces a second bot and config surface; revisit only
   if update volume becomes a burden. Do not run both.
9. **Pre-commit hooks** — a `pre-commit` config running `spotless:apply`
   scope, whitespace, and large-file checks for human contributors. Agent
   hooks already exist under `.cursor/hooks/`.

### Phase e — Java 21 runtime migration

**Done on `develop`:** [#237](https://github.com/Mika3578/habitv/pull/237)
merged (`release 21`, OpenJFX, packagers in reactor, required CI workers
`*-java21`). JAXB `javax` → `jakarta` 3.x was already merged as
[#306](https://github.com/Mika3578/habitv/pull/306).

Remaining follow-ups (each its own PR):

1. Confirm live GitHub ruleset contexts match
   `docs/github-rulesets/protect-develop.json` (maintainer).
2. Review Jakarta 4.x Dependabot majors separately after 21 soaks.
3. jpackage CI per OS — Drafts [#319](https://github.com/Mika3578/habitv/pull/319)
   (Linux) and [#352](https://github.com/Mika3578/habitv/pull/352) (Windows);
   macOS later; #173 closed — see phase (g).
4. Optional mechanical leftovers with OpenRewrite
   (`UpgradeToJava21` / later `UpgradeToJava25`) only when needed; prefer
   fixing libraries over sprinkling `--add-opens`.
5. Java 25 is the next baseline step after 21 soaks.

### Phase f — provider restoration

Umbrella [#175](https://github.com/Mika3578/habitv/issues/175) is **closed**.
Per-provider restoration remains last in program order: one module per
change, offline fixtures first:

- [#254](https://github.com/Mika3578/habitv/issues/254) TF1+ (in flight: PR
  [#265](https://github.com/Mika3578/habitv/pull/265))
- [#255](https://github.com/Mika3578/habitv/issues/255) Arte
- [#259](https://github.com/Mika3578/habitv/issues/259) Clubic (draft #231)
- [#258](https://github.com/Mika3578/habitv/issues/258) SFR (draft #229)
- [#257](https://github.com/Mika3578/habitv/issues/257) L'Équipe (draft #230)
- [#168](https://github.com/Mika3578/habitv/issues/168) MLS Soccer (draft #226)
- [#225](https://github.com/Mika3578/habitv/pull/225) RTBF Auvio
- Remaining 2026-09 provider drafts (#214–#223, #228) as capacity allows,
  ordered by the yt-dlp/provider priority guide (#261).

### Phase g — release automation and update-site republish

1. **Release automation** — adopt
   [release-please](https://github.com/googleapis/release-please-action)
   with `release-type: maven`: it parses Conventional Commits (already
   CI-enforced), maintains `CHANGELOG.md`, opens a Release PR, bumps all
   `pom.xml` versions recursively, tags, and creates the GitHub Release —
   closing the gap since 4.1.0 (2017). Configure `target-branch: develop`.
   Caveat: a PR created with the default `GITHUB_TOKEN` does not trigger
   other workflows; use a PAT secret so the Release PR runs required checks.
   The existing `validate-versions.yml` bump-consistency job must be aligned
   with (or replaced by) release-please's version PRs.
2. **Packaging** — `jpackage` native installers per OS (Windows MSI, macOS
   DMG 11+, Linux DEB/RPM on GTK3) built on their own runners, `jlink`
   runtime image with platform JavaFX jmods, Docker image for the console
   fat JAR. Packagers are in the reactor after
   [#237](https://github.com/Mika3578/habitv/pull/237). In flight: Drafts
   [#319](https://github.com/Mika3578/habitv/pull/319) (Linux) and
   [#352](https://github.com/Mika3578/habitv/pull/352) (Windows); then
   clean-host verification [#339](https://github.com/Mika3578/habitv/issues/339) /
   [#340](https://github.com/Mika3578/habitv/issues/340) and RC gate
   [#344](https://github.com/Mika3578/habitv/issues/344).
3. **Artifacts** — attach SHA-256 checksums (Open
   [#310](https://github.com/Mika3578/habitv/pull/310) / [#342](https://github.com/Mika3578/habitv/issues/342))
   and the CycloneDX SBOM to each GitHub Release; signing later.
4. **Update-site republish** (`Mika3578/habitv-repo`, GitHub Pages; last
   published 2026-05-30; tracked by [#341](https://github.com/Mika3578/habitv/issues/341)).
   Maintainer-only; this repository cannot be pushed to from CI. Needed:
   - Build the current plugin set and publish the full repository with the
     `static-repo-deploy` / `static-repo-publish` profiles into a local
     `habitv-repo` checkout (`scripts/static-repo/`; PowerShell wrappers use
     `HABITV_REPO_DIR`).
   - Regenerate the update manifest with
     `publish-repository-extras.ps1` so every active plugin appears — the
     published manifest (2026-05-19) is missing later plugin additions
     (for example `novo19`) and pins `youtube`, `arte`, `francetv` at older
     versions than `develop` now has.
   - Include per-artifact SHA-256 (phase (c) step 1) in the regenerated
     manifest format.
   - Commit and push to `habitv-repo` `main`; Pages picks it up.
   - Afterwards, re-verify a real client update check against the HTTPS
     update base.

## Known leftovers

- Email plugin tests and sample `config.xml` still contain illustrative
  credentials — do not reuse; dedicated cleanup later.
- Packagers `application/habiTv-linux` / `habiTv-windows` are in the reactor
  on Java 21 / OpenJFX; finish jpackage CI and installer verification in
  phase (g) (Drafts [#319](https://github.com/Mika3578/habitv/pull/319),
  [#352](https://github.com/Mika3578/habitv/pull/352); issues
  [#339](https://github.com/Mika3578/habitv/issues/339)–[#344](https://github.com/Mika3578/habitv/issues/344)).
- Shade duplicate-class warnings on fat JARs (JAXB/Activation overlap)
  are a known packaging smell, not a docs task.
- Confirm live ruleset contexts stay aligned with
  `docs/github-rulesets/protect-develop.json` after the #237 flip
  (maintainer).
- Maven Wrapper, Enforcer, Spotless, Scorecard, and release-please remain
  phase (d)/(g) gaps.

## Sequencing notes

- **Platform track:** #237 merged; packaging next (#319 / #352 / `jpackage`
  per OS, then #339 / #340 / #344). Do not reopen Java 8 packaging paths.
- **Update site:** land #310 → #342 → #341 before broad provider restore.
- **yt-dlp / download UX:** core issues closed; remaining polish is #317 and
  lifecycle Drafts. Structured options and mux suffix already landed
  (#296, #301).
- **Lifecycle:** rebase and land #318 when gates allow; then #345 / #346 and
  #336 / #337 with offline tests only.
- **Providers:** umbrella #175 closed; phase (f) restoration is last in the
  program order.
- Phases (a) and open CI hygiene PRs proceed in parallel with packaging soak.
- Phase (d) Spotless / Wrapper / Enforcer can land now that required CI uses
  JDK 21 — diagnostic first, then required when green on `develop`.
- **Autonomy:** agents Draft and validate; humans merge, import rulesets, and
  own secrets / release publishing.

## Sources

- [OpenRewrite — Migrate to Java 21](https://docs.openrewrite.org/running-recipes/popular-recipe-guides/migrate-to-java-21) and [rewrite-migrate-java](https://github.com/openrewrite/rewrite-migrate-java) (composite LTS recipes, dry-run workflow, source-available licensing)
- [Managing a merge queue](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/configuring-pull-request-merges/managing-a-merge-queue) (`merge_group` before enabling a queue)
- [Cryptomator Windows installer workflow](https://github.com/cryptomator/cryptomator/blob/develop/.github/workflows/win-exe.yml) and [RecordRelay jpackage matrix](https://github.com/MstroCA/recordrelay/blob/release/.github/workflows/release.yml)
- [Addy Osmani — AGENTS.md](https://addyosmani.com/agents/15-agents-md/) (concise agent instructions)
- [yt-dlp core tests / fixtures](https://github.com/yt-dlp/yt-dlp/blob/5d5b634d/.github/workflows/core.yml) (offline vs download separation)
- [Java 8 to 21 migration guide](https://katyella.com/blog/java-8-to-21-migration-guide/) (dependency audit, jdeps, illegal reflective access, add-opens discipline)
- [Maven — Configuring for Reproducible Builds](https://maven.apache.org/guides/mini/guide-reproducible-builds.html) (`project.build.outputTimestamp`, `artifact:check-buildplan`, `artifact:compare`)
- [Maven Enforcer built-in rules](https://maven.apache.org/enforcer/enforcer-rules/) and [reactorModuleConvergence](https://maven.apache.org/enforcer/enforcer-rules/reactorModuleConvergence.html)
- [Maven Wrapper](https://maven.apache.org/tools/wrapper/)
- [Spotless Maven plugin](https://github.com/diffplug/spotless/blob/main/plugin-maven/README.md) (JVM 17+ requirement, `ratchetFrom`, step ordering)
- [Java static analysis comparison 2026](https://www.pistack.xyz/posts/2026-09-07-java-static-analysis-checkstyle-spotbugs-pmd-comparison/) (Checkstyle/PMD/SpotBugs tiering) and [static analysis integration guide](https://www.devarmor.com/blog/static-code-analysis-java) (Error Prone placement, new-findings-only gating)
- [JaCoCo report-aggregate](https://www.jacoco.org/jacoco/trunk/doc/report-aggregate-mojo.html) and [no aggregate-check limitation](https://github.com/jacoco/jacoco/issues/902)
- [OpenRewrite — JUnit 4 to Jupiter](https://docs.openrewrite.org/running-recipes/popular-recipe-guides/migrate-from-junit-4-to-junit-5) and [JUnit 5 migration guide](https://howtodoinjava.com/junit/junit-5-vs-junit-4/) (junit-bom + Vintage transition)
- [Renovate bot comparison](https://docs.renovatebot.com/bot-comparison/) and [automerge guidance](https://docs.renovatebot.com/key-concepts/automerge/)
- [actions/setup-java caching](https://github.com/actions/setup-java/blob/main/README.md) and [GitHub Docs — Java with Maven](https://docs.github.com/en/actions/tutorials/build-and-test-code/java-with-maven)
- [release-please action](https://github.com/googleapis/release-please-action/) and [Maven strategy](https://github.com/googleapis/release-please/blob/HEAD/docs/java.md) (recursively bumping `pom.xml`, SNAPSHOT release PRs, PAT caveat)
- [CycloneDX Maven plugin via Eclipse security handbook](https://csi.eclipse.dev/security-handbook/sbom/howto.html), [OWASP DevSecOps SBOM guidance](https://owasp.github.io/DevSecOpsGuideline/2-Process/2-3-Build/2-3-6-Supply-Chain-Security/2-3-6-1-SBOM/), [osv-scanner SARIF workflow](https://github.com/octaviospain/lirp/blob/6fe6762d/.github/workflows/osv-scanner.yml)
- [OWASP dependency-check Maven](https://dependency-check.github.io/DependencyCheck/dependency-check-maven/) (NVD mirror caveat)
- [ossf/scorecard-action](https://github.com/ossf/scorecard-action/) (SHA pinning, `cache-mode: none`, `id-token: write`)
- [Signed desktop update manifests](https://omnihorn.com/blog/sign-desktop-app-updates) and [update trust chain](https://www.deputyos.com/docs/security/update-trust-chain/) (Ed25519/minisign, SHA-256 manifest, version binding, anti-downgrade)
