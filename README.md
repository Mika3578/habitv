# HabiTV

HabiTV is a Maven application that watches French TV replay catalogues
and saves new episodes via provider and downloader plugins (yt-dlp, curl,
ffmpeg, …).

Canonical repository: [Mika3578/habitv](https://github.com/Mika3578/habitv).
Integration branch: [`develop`](https://github.com/Mika3578/habitv/tree/develop).

## Status

Current **build/runtime baseline is Java 21**. Java **25** is next.
Full table: [`docs/development.md`](docs/development.md).

The Maven reactor and console path are the working baseline. Many
provider sites have changed. Runtime updates use HTTPS
[habitv-repo](https://mika3578.github.io/habitv-repo/runtime/4.3/).

## Pausing downloads

Single and batch downloads share the same duplicate checks. The first
category scan can index episodes without downloading them. You can confirm
a single download of an indexed episode. If its video is already in the
download folder, move or rename it first. Adding an episode again or
refreshing the list leaves paused transfers on hold.

In the desktop download list, right-click an episode to pause it. Wait for
the worker to stop, then choose Resume (Reprendre). After reopening HabiTV,
refresh the provider or open the category to restore matching paused rows.
HabiTV matches the provider, category ID and episode ID. If the ID is
missing or empty, it uses the episode name within that provider and category.
Resuming a partial file requires the same destination, settings and work files.
The pause record stores fingerprints and transfer progress. Provider URLs
and credentials are obtained from the current session. A changed or missing
checkpoint may require discarding the paused entry before starting again.

yt-dlp can reuse completed fragments when it has a valid checkpoint,
including with `--no-part`.
Without a usable checkpoint, a transfer may restart from the beginning.
Retry a failed download after reconnecting. Clearing the list removes
completed entries and keeps paused and failed transfers available.
To abandon a queued or active transfer, choose Cancel (Annuler) and confirm.
For paused or failed transfers, choose Delete (Supprimer). Both actions
remove the selected episode’s temporary files after its worker stops and
preserve completed media and download history.

## Build

JDK 21, Maven 3.9+, Git. Commands: [`docs/development.md`](docs/development.md).

```bash
mvn -B -ntp -DskipTests validate
```

## Layout

`fwk/` (API + framework), `application/` (core, console, JavaFX GUI),
`plugins/` (providers, downloaders, exporters).
`application/habiTv-linux` and `application/habiTv-windows` are packaging
modules in the default reactor. See [`docs/architecture.md`](docs/architecture.md).

## Providers

Do not assume a module works because it compiles. HabiTV supports only
public, user-authorized workflows. Status: [`docs/providers.md`](docs/providers.md).

## Docs

| | |
|--|--|
| [`docs/development.md`](docs/development.md) | JDK, Maven, run, CI |
| [`docs/configuration.md`](docs/configuration.md) | XML config and naming |
| [`docs/troubleshooting.md`](docs/troubleshooting.md) | Common failures |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | How to contribute |
| [`AGENTS.md`](AGENTS.md) | Agent and public git-text rules |
| [`SECURITY.md`](SECURITY.md) | Vulnerability reporting |

No `LICENSE` file yet — treat sources as proprietary until one is added.
