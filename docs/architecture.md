# Architecture

Current HabiTV layout for maintainers. This is not a redesign proposal.

Related: [`development.md`](development.md), [`providers.md`](providers.md),
[`configuration.md`](configuration.md), [`download-progress.md`](download-progress.md),
[`provider-configured-download.md`](provider-configured-download.md).

## What the application does

HabiTV scans French TV replay (catch-up) catalogues through **provider
plugins**, saves new episodes through **tool plugins** (usually external
tools such as yt-dlp, curl, or ffmpeg), and optionally runs **exporter**
commands. Users select categories in `grabconfig.xml`; a daemon or CLI pass
fetches only episodes that are not already indexed.

Interfaces:

- **Console** (`application/consoleView`) — supported modernization baseline
- **Tray / JavaFX GUI** (`application/trayView`, `application/habiTv`) —
  Java 21 + OpenJFX; packaging is tracked separately

## Maven reactor

Root parent: `com.dabi.habitv:parent:4.1.0-SNAPSHOT` (`pom.xml`).
Default reactor: **37 modules** (`mvn -B -ntp -DskipTests validate` on
2026-11-11), including the packaging modules listed below.

```
.
├── pom.xml                 # parent aggregator
├── fwk/
│   ├── api/                # plugin interfaces and DTOs
│   └── framework/          # shared plugin/runtime helpers, updater
├── application/
│   ├── core/               # grab/config, tasks, plugin manager
│   ├── consoleView/        # CLI fat JAR
│   ├── trayView/           # JavaFX tray UI
│   ├── habiTv/             # GUI launcher
│   ├── habiTv-linux/       # Linux installer packaging
│   └── habiTv-windows/     # Windows installer packaging
├── plugins/                # provider, downloader, and exporter modules
└── build/static-repo-publisher/   # only with -Pstatic-repo-deploy / -Pstatic-repo-publish
```

Packaging modules `application/habiTv-linux` and
`application/habiTv-windows` build on Java 21 with OpenJFX Maven
dependencies; installers are produced only with their opt-in profiles. Java compiler/CI baseline:
[`development.md`](development.md).

Confirm the live module list with:

```bash
mvn -B -ntp validate
```

## Plugin system

Plugins are separate JARs loaded at runtime from a `plugins/` directory
next to the application, or resolved from the static update repository.

| Kind | Role | Examples |
|------|------|----------|
| Provider | Categories and episodes | `francetv`, `youtube`, `arte`, `novo19` |
| Downloader | Fetch media (`PluginDownloaderInterface`) | `youtube` (yt-dlp), `curl`, `ffmpeg`, `aria2` |
| Exporter | Post-fetch commands | `cmd`, `rclone` |
| Mailbox input | POP3/IMAP ingest | `email` |

A provider may delegate media fetch to another plugin (France.tv and NOVO19
delegate to the YouTube/yt-dlp plugin).

Inventory, status, and legal limits: [`providers.md`](providers.md).
Optional configured download shape (per provider, separate PRs):
[`provider-configured-download.md`](provider-configured-download.md).

## Configuration and user data

Typical files: [`configuration.md`](configuration.md). Existing user files
must stay loadable; do not change defaults silently.

Category watch and naming: [`configuration.md`](configuration.md).

## Updates

Runtime updates pull plugin JARs (and optional tool zips) from the HTTPS
static repository:

`https://mika3578.github.io/habitv-repo/runtime/4.3/`

Runtime distributions are isolated by framework major and minor version.
Plugin versions advance independently. A plugin manifest row can carry an
eighth field with the build parent's major and minor version, such as
`4.3`. Both publishers read the parent from the JAR's embedded Maven POM.
An explicit line must match the running framework. Legacy rows without it
must match the exact major and minor components of the plugin version.
If the manifest lists a plugin but no entry qualifies, resolution stops.
Directory listings cannot override this decision. Snapshot eligibility
is checked separately.
Plugin updates replace only the requested JARs after verification. Local
plugins absent from the list remain installed, including legacy providers.
When both forms exist, a successfully loaded plugin such as `youtube.jar`
takes priority over versioned copies such as `youtube-4.1.jar`.
If it fails to load, versioned copies are tried in descending alphanumeric
order until one provides a working plugin.
Each update run looks up its own manifest. A failed lookup can be retried
on the next run. Before creating or replacing a canonical JAR, the
updater checks matching versioned JARs because one may be the active
fallback. It uses Implementation-Version to skip older plugin
versions and keeps a release over its matching snapshot. A snapshot can
refresh at the same version or advance to the corresponding release.
Each active plugin retains its class loader for resource reads.
Before updating, the manager closes these loaders so Windows can replace
the archives. It reloads the installed plugins even after a failed update.
Remove retired plugins manually once their replacements are working.

Updates require a SHA-256 checksum in the manifest for every plugin
and tool (hex, optionally prefixed with `sha256:`). Missing digests, including
metadata and directory fallbacks, prevent installation. A mismatch discards
the temporary download and keeps the previous file. Enabling snapshot
versions changes version selection only. Snapshots require checksums too.
The static-repository generators
(`publish-repository-extras.ps1`, `generate_repository_metadata.py`) write
the checksum for every plugin and tool entry.

See [`development.md`](development.md). Disable with
`-Dhabitv.update.enabled=false`. The old `dabiboo.free.fr` HTTP
repository is historical only ([`history.md`](history.md)).

## Packaging today

| Artifact | How to get it | Notes |
|----------|---------------|--------|
| Console fat JAR | `mvn -B -ntp -DskipTests -pl application/consoleView -am package` | `application/consoleView/target/consoleView-*-SNAPSHOT-all.jar` |
| Console Docker image | `docker build -t habitv-console .` | Headless JRE 21 image with local-mode config under `/app`; see root `Dockerfile` |
| GUI uber JAR | Full package on **JDK 21** | OpenJFX comes from Maven dependencies |
| Windows / Linux installers | Opt-in profiles `windows-jpackage` / `linux-jpackage` | Needs the platform packaging tools |

Exact commands: [`development.md`](development.md).
