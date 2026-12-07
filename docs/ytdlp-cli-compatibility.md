# yt-dlp CLI options (HabiTV)

Structured download options apply to the shared `youtube` / yt-dlp tool plugin.
Category-level `ARGUMENTS` still override the built-in command (including global
subtitle and quality preferences).

## Defaults (safe baseline)

| Area | Default |
|------|---------|
| Quality | `best` — merged MP4 format string in `YtDlpBuiltInCommandBuilder` |
| Cookies | disabled (no `--cookies` / `--cookies-from-browser`) |
| Subtitles | off (`embedSubtitles` false, write-subs false) |
| Auto-generated subs | never enabled (`--write-auto-subs` not used) |
| Expert args | empty |

## Quality profiles

Configured via `ytdlpQualityProfile` in `configuration.xml` or the tray
configuration tab. Maps to yt-dlp `-f` selectors (offline-tested in
`YtDlpBuiltInCommandBuilderTest`):

- `best` — legacy default merged MP4 selector
- `max-1080p` — height capped at 1080
- `720p` — height capped at 720
- `audio-only` — `ba/b` without `--merge-output-format mp4`
- `custom` — uses `ytdlpCustomFormat` as the `-f` string

## Cookies

Opt-in only: `ytdlpCookiesFromBrowser` adds `--cookies-from-browser` with the
profile string you provide (for example `firefox` or `chrome:Default`).
HabiTV does not store raw cookie files in configuration. Command logs redact
cookie-related flags via `ExecutorOutputSanitizer`.

## Subtitles

- **Embed** — global `embedSubtitles` checkbox → `--embed-subs` with
  `ytdlpSubtitleLanguages` (default `fr.*,fr,en.*,en,-live_chat`).
- **Write sidecar** — `ytdlpWriteSubtitles` → `--write-subs` with the same
  language list. Mutually exclusive with embed in the UI.
- Auto-generated subtitles remain off unless a future option adds them
  explicitly.

## Expert arguments

`ytdlpExpertArgs` appends extra flags to the built-in video command. Treat this
field as sensitive: do not paste secrets into shared logs.

## Related

- [`ytdlp-reliability.md`](ytdlp-reliability.md) — preflight, tests, Windows
- [`providers.md`](providers.md#yt-dlp) — plugin id and high-level defaults