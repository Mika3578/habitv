# Modernization

Durable direction, current tooling inventory, and a phased roadmap. Actionable
work lives in GitHub issues and PRs; this page records the chosen order and the
reasoning behind each tooling decision. Sources consulted through December 2026
are listed at the bottom.

## Snapshot (2026-12-27)

| Item | State |
|------|--------|
| Merge baseline on `develop` | **Java 21** + OpenJFX ([#237](https://github.com/Mika3578/habitv/pull/237) **merged**) |
| Jakarta XML Binding | API and runtime 4.x (#349), code generation #351 |
| yt-dlp core UX / tool hardening | Issues [#167](https://github.com/Mika3578/habitv/issues/167), [#160](https://github.com/Mika3578/habitv/issues/160), [#169](https://github.com/Mika3578/habitv/issues/169), [#170](https://github.com/Mika3578/habitv/issues/170), [#256](https://github.com/Mika3578/habitv/issues/256) **closed**; [#296](https://github.com/Mika3578/habitv/pull/296), [#301](https://github.com/Mika3578/habitv/pull/301) merged |
| Provider graceful-degradation umbrella | **Closed** [#175](https://github.com/Mika3578/habitv/issues/175) |
| SBOM + OSV / CI gate / SemVer | Merged [#312](https://github.com/Mika3578/habitv/pull/312), [#262](https://github.com/Mika3578/habitv/pull/262), [#253](https://github.com/Mika3578/habitv/pull/253) |
| Packaging | Windows MSI #352, macOS DMG #353 and Docker #354 merged. Linux installer checks tracked in #319. |
| Update checksums | Manifest #310 and client #362 merged. #342 closed. |
| Release | #338, #339 and #340 closed. #341, #343 and #344 remain open. |
| Downloads | Queue #318 merged. Existing media #345, cleanup #346 and restart recovery #364 remain open. |
| Quality helper setting | Open #317 |
| Next runtime target | **Java 25** after 21 soaks |

## Current direction (modernization program)

Ordered migration: **JAXB Jakarta** and **Java 21 + OpenJFX** are on
`develop` ([#306](https://github.com/Mika3578/habitv/pull/306),
[#237](https://github.com/Mika3578/habitv/pull/237)). Active platform work is
**packaging, update-site, and release gates**.

1. **Platform — packaging after Java 21**
   Runtime baseline is `release 21` with OpenJFX and packagers in the reactor.
   See phase g for the installer checks and release conditions.
2. **yt-dlp download UX** — core path, mux, and execution-hardening issues are
   closed ([#167](https://github.com/Mika3578/habitv/issues/167),
   [#160](https://github.com/Mika3578/habitv/issues/160),
   [#169](https://github.com/Mika3578/habitv/issues/169),
   [#170](https://github.com/Mika3578/habitv/issues/170)); structured options /
   mux suffix landed ([#296](https://github.com/Mika3578/habitv/pull/296),
   [#301](https://github.com/Mika3578/habitv/pull/301)). Remaining: quality
   helper Draft [#317](https://github.com/Mika3578/habitv/pull/317). One
   concern per PR.
3. **Download lifecycle** — #318 serialized refresh and introduced queue
   reservations. Queue and recovery matching require the same provider
   and category ID. Compare episode IDs when both are present. Fall back
   to the episode name only when both IDs are missing or empty. A record
   with an ID cannot match one without an ID. Preserve existing media and
   resumable files while extending restart recovery.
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

## Changes requiring dedicated PRs

Java baseline bump (for example 21 → 25), future JAXB major upgrades,
reactor topology, updater URL changes, batch dependency majors, and
cross-OS jpackage CI. Run each as a dedicated single-concern migration
(it may span the modules that concern requires). Compatibility jobs on
non-baseline JDKs stay diagnostic (`continue-on-error`); required merge
gates are the Java 21 workers and stable aggregates.

## Agent autonomy (boundaries)

Agents may open Draft PRs, run offline validation, and iterate on CI for
single-concern tasks (platform follow-ups, yt-dlp argv fixtures, lifecycle
fixes, hygiene tooling). Require maintainer authorization for protected branch merges,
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
| JDK compatibility matrix, macOS validation on develop and Windows validation on master | Present (diagnostic) | `ci-maven.yml`, `build.yml` |
| Maven dependency cache in CI | Present (`setup-java` `cache: maven` in the shared JDK action) | [`.github/actions/setup-build-jdk`](../.github/actions/setup-build-jdk/action.yml) |
| Static analysis | CodeQL + SonarCloud + Snyk | `codeql.yml`, SonarCloud, Snyk checks |
| SBOM + OSV scan | Diagnostic: aggregate CycloneDX SBOM (artifact) scanned by OSV-Scanner, SARIF to code scanning; weekly and on `develop` POM changes | [`sbom.yml`](../.github/workflows/sbom.yml) |
| Dependency review on PRs | `actions/dependency-review-action`, fails on high severity | `dependency-review.yml` |
| Dependency updates | Dependabot: Maven weekly (grouped minor/patch, major updates ignored for legacy javax.xml.bind and javax.mail artifacts) + grouped GitHub Actions | [`dependabot.yml`](../.github/dependabot.yml) |
| Conventional Commits + reactor version consistency | CI validated | `validate-versions.yml` (parent bump at release, not per PR) |
| Agent policy layout checks | `agent-policy`, `agent-policy (windows)` | `agent-policy.yml` |
| Branch protection | linear history, pull requests, required checks, code scanning and quality rules | [`github-rulesets/`](github-rulesets/README.md) |
| Editor formatting | `.editorconfig`, `.vscode/java-formatter.xml` (Eclipse formatter) | repository config |
| Changelog | Keep a Changelog `CHANGELOG.md` with an `Unreleased` section | `CHANGELOG.md` |
| Stale triage | weekly `actions/stale`, 45 days for PRs | `stale.yml` |

Everything else below is a gap relative to current (2025–2026) practice for
Java desktop Maven multi-module applications on an LTS baseline.

## Phased roadmap

Java 21 is the baseline. Finish packaging and update-site verification,
then download lifecycle improvements. Address obsolete providers and CI
hygiene before selective restoration. Backlog triage runs in parallel.

Keep changes focused on one concern. Limit each provider restoration to one module.
Phases (a)–(g) below keep historical detail; execution follows the numbered
program in **Current direction**, not the old “JDK last” sequencing.

### Phase a — PR backlog hygiene

Goal: a short, live backlog where every open PR is either moving, waiting on
an explicit blocker, or closable. Rules for this phase:

- Never close or force-push another contributor's branch or PR; never rename
  an open PR head (GitHub closes it).
- Before a squash merge, verify the final commit, current reviews, resolved
  threads, required checks, applicable live tests and maintainer authorization.
- Prefer finishing small PRs over starting new ones.

The snapshot above records the integration baseline. Check the
[open pull requests](https://github.com/Mika3578/habitv/pulls) before
starting work. Prioritize outstanding correctness fixes, then review
dependent UI changes in order (#269, #235).

### Phase b — core download correctness

**Landed:** [#256](https://github.com/Mika3578/habitv/issues/256) via
[#286](https://github.com/Mika3578/habitv/pull/286);
[#167](https://github.com/Mika3578/habitv/issues/167),
[#160](https://github.com/Mika3578/habitv/issues/160),
[#245](https://github.com/Mika3578/habitv/issues/245) closed.

Remaining polish (one concern per PR):

1. Quality helper setting — Draft [#317](https://github.com/Mika3578/habitv/pull/317).
2. Follow the integrated queue work (#318, #336) with media protection
   (#345, #337), temporary file cleanup (#346) and restart recovery (#364, #358).

### Phase c — update and execution chain security

**Landed:** [#169](https://github.com/Mika3578/habitv/issues/169),
[#170](https://github.com/Mika3578/habitv/issues/170),
[#166](https://github.com/Mika3578/habitv/issues/166) closed as tracked
work; diagnostic SBOM + OSV ([#312](https://github.com/Mika3578/habitv/pull/312));
CI governance gate ([#262](https://github.com/Mika3578/habitv/pull/262)).

Still open / staged:

1. Manifest generation (#310) and strict client verification (#362, #342)
   landed. Verify compatible distribution artifacts separately (#341).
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
   - Error Prone runs during compilation. Pilot it in a diagnostic Java 21
     job and check compatibility with Java 25 before making it required.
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
8. **Dependency updates** — keep Dependabot. Its Maven configuration
   ignores major updates to `javax.xml.bind:jaxb-api` and `javax.mail:mail`.
   Revisit Renovate only if update volume warrants a change.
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
2. Keep the Jakarta XML Binding 4.x API and runtime aligned (#349, #351).
3. Complete the remaining packaging checks in phase g.
4. Optional mechanical leftovers with OpenRewrite
   (`UpgradeToJava21` / later `UpgradeToJava25`) only when needed; prefer
   fixing libraries over sprinkling `--add-opens`.
5. Java 25 is the next baseline step after 21 soaks.

### Phase f — provider restoration

The provider umbrella [#175](https://github.com/Mika3578/habitv/issues/175)
is closed. Check the [provider guide](providers.md) before restoring a module.
Start with offline fixtures and use the live provider profile for network
checks. Track the existing work on beIN SPORTS (#224), MLS Soccer (#226),
Global News (#227) and 6play (#233) individually.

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
2. **Packaging** — [#352](https://github.com/Mika3578/habitv/pull/352) verifies the
   Windows MSI on a separate runner and [#354](https://github.com/Mika3578/habitv/pull/354)
   exercises the headless JRE 21 container. #319 installs the Debian package
   on a separate runner and #353 checks the diagnostic macOS DMG. An unsigned
   diagnostic artifact is insufficient for release approval.
3. **Artifacts** — attach release checksums and a CycloneDX SBOM. The
   updater checksums cover plugin files separately.
4. **Update site** — [#341](https://github.com/Mika3578/habitv/issues/341) tracks
   compatibility between the client and the distribution. Stage the current
   plugin set with the static repository profiles. Regenerate the manifest,
   verify each checksum, and test the actual client against staging.
   Publish only with maintainer authorization via a reviewed distribution PR.
   Verify the deployed HTTPS endpoint before integrating a dependent client.
5. **Release decision** — verify the [provider checklist](provider-release-checklist.md),
   license notices (#343), candidate CI and the remaining conditions in
   [#344](https://github.com/Mika3578/habitv/issues/344). A tag or GitHub
   Release requires separate maintainer authorization.

## Runtime notice check

Build both shaded JARs from a clean checkout and export their runtime classpaths.

```sh
mvn -B -ntp -pl application/habiTv -am clean package dependency:build-classpath -Dmdep.outputFile=target/runtime-classpath.txt -DincludeScope=runtime
python3 scripts/ci/verify-runtime-notices.py
```

With a custom Maven repository, pass its directory to the verifier with
`--repository`. Use Python 3.9 or later.

The application and console JARs retain dependency documents under
`META-INF/third-party/` in Maven repository layout. The verifier compares
the paths and bytes with the original runtime JARs. Missing, stale or
changed documents fail the check. Review every dependency reported without
an embedded notice separately. Record the results in #343 before tagging.

The runtime JAR for istack-commons-runtime 4.1.3 omits its documents.
Both shaded applications include the [license](https://github.com/eclipse-ee4j/jaxb-istack-commons/blob/ba851e96f522abfdd38bd92179c1877aaad716ba/LICENSE.md)
and [notice](https://github.com/eclipse-ee4j/jaxb-istack-commons/blob/ba851e96f522abfdd38bd92179c1877aaad716ba/NOTICE.md)
from the upstream tag.

The JSpecify, Error Prone and J2ObjC annotation JARs also omit their license
files. Their versioned notices collect the distinct copyright lines from
the matching Maven sources and link to the corresponding upstream commits.
The Apache 2.0 text matches JSpecify's LICENSE, Error Prone's COPYING and
the first license in J2ObjC's LICENSE. Only the J2ObjC annotations are
included from that repository.

ROME 1.0 omits the license declaration from its POM. The 117 Java files
in its Maven source archive match the Debian 1.0 upstream archive after
line ending normalization. The Debian 1.0-6 copyright file identifies the
upstream license as Apache 2.0. The versioned ROME notice links to both
source packages. The empty Guava ListenableFuture artifact contributes
Maven metadata and inherits its license from guava-parent 26.0-android.

When upgrading any dependency listed in `SUPPLEMENTAL`, make these changes
together.

1. Replace the versioned directory under `application/notices` with documents
   verified against the new release. Preserve upstream bytes and refresh
   source links and copyright lines in locally assembled notices.
2. Update the `SUPPLEMENTAL` coordinate key (group path, artifact and version)
   and verify both SHA-256 digests in `scripts/ci/verify-runtime-notices.py`.
   Update changed digests. Reuse `APACHE_2` only for an exact match.
3. Update versioned paths in `scripts/ci/test_runtime_notices.py`. On every
   istack version change, move the version-specific `LICENSE.md` whitespace
   rule in `.gitattributes` to the new path or remove it if the new upstream
   file has no trailing whitespace. Remove the rule when retiring istack.
   Keep the shared byte-preservation rule for all supplemental documents.
4. Run the regression tests and verify both rebuilt JARs. Remove obsolete
   documents and mappings when a dependency leaves the runtime.

The graphical JAR carries five documents for the separate OpenJFX modules
under `META-INF/third-party/openjfx/21.0.13.1/`. The console does not use
OpenJFX. The [21.0.13.1+1 source tree](https://github.com/openjdk/jfx21u/tree/5497f2f46abff58bea405b310fb6c9670686709e)
provides LICENSE, ADDITIONAL_LICENSE_INFO and ASSEMBLY_EXCEPTION at its
root and jpeg_fx.md and mesa3d.md under `modules/javafx.graphics/src/main/legal`.

When changing OpenJFX, review the legal files of every shipped module.
Replace the versioned directory under `application/habiTv/notices/openjfx`,
update the source reference and move or remove the version-specific
whitespace rule in `.gitattributes`. Synchronize the root POM's
`<openjfx.version>` property, the GUI POM file list, the verifier's OpenJFX
version, module set and SHA-256 values, and the test fixture. Verify both rebuilt JARs and check the
installed packages. The classpath check distinguishes module descriptors
from Maven placeholders. It does not inspect the installed JavaFX binaries.

Review the project license, bundled Java runtime, plugins, tools and
artwork independently.

## Known leftovers

- Finish installation and distribution verification in phase g. Record
  outstanding requirements or explicit waivers in #344.
- Shade duplicate-class warnings on fat JARs (JAXB/Activation overlap)
  are a known packaging smell, not a docs task.
- Confirm live ruleset contexts stay aligned with
  `docs/github-rulesets/protect-develop.json` after the #237 flip
  (maintainer).
- Maven Wrapper, Enforcer, Spotless, Scorecard, and release-please remain
  phase (d)/(g) gaps.

## Sequencing notes

- Finish the platform and distribution checks in phase g. Installer and
  Docker checks are in place. Compatible plugin distribution and license
  notices still need verification.
- Keep download lifecycle changes separate. Verify existing files before
  cleanup changes and test pause and resume after each integration.
- Continue CI hygiene in parallel. Introduce diagnostic tooling before
  making it required on develop. Restore providers one module at a time.
- Maintainers control release publication, repository rules and credentials.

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
