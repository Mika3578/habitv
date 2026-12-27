# Provider release checks

Use the [priority queue](provider-triage.md) P0 modules and the validated
TF1+ module from [provider status](providers.md). Run on the candidate
commit with Java 21. Record the commit, OS, date, tool versions and results
in the release checklist (#344). Repeat affected checks after changes.

## Offline fixtures

```sh
mvn -B -ntp -pl plugins/francetv,plugins/novo19,plugins/arte,plugins/tf1plus,plugins/youtube -am test
```

Check each module's test summary. A skipped live test is expected here.
Investigate any failed fixture before starting network checks.

## Live checks

Use the explicit live profile with permission and only accessible media.
Keep local configuration and signed URLs out of reports.

```sh
mvn -B -ntp -Plive-provider-tests -pl plugins/arte,plugins/francetv -am "-Dtest=ArtePluginManagerTest,FranceTvPluginManagerTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
mvn -B -ntp -Plive-provider-tests -pl plugins/arte -am "-Dhabitv.liveTests=true" "-Dtest=ArteYtDlpLiveDownloadTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
mvn -B -ntp -Plive-provider-tests -DskipTests package
```

The first command exercises discovery with mock downloaders. The second
requires yt-dlp and FFmpeg on PATH and decodes audio and video from a short
ARTE clip. Check the named tests actually ran. Use the resulting application
and matching plugins in a fresh test directory for the manual checks below.

| Module | Discovery | Retrieval |
| --- | --- | --- |
| France.tv | Browse a public programme and list episodes. | Play an accessible replay saved via yt-dlp. |
| NOVO19 | Expand a programme and inspect episode metadata. | Save and play a public episode. |
| ARTE | Expand a language, page and listing. | Verify the automated clip and a replay selected in the UI. |
| TF1+ | Refresh the catalogue and open an available episode. | Verify playback with the configured helper where access permits. |
| YouTube / yt-dlp | Check the configured executable and version. | Submit a public video through manual download and verify playback. |

For each row, record discovery and retrieval separately. Verify a final
media file with audio and video, a usable duration and no leftover partial
file. Check playback near the start and end. Use a separate output directory
for every run.

| Module | Commit | Fixture result | Live discovery | Live retrieval | Evidence or issue/PR |
| --- | --- | --- | --- | --- | --- |
| France.tv | | Pending | Pending | Pending | |
| NOVO19 | | Pending | Pending | Pending | |
| ARTE | | Pending | Pending | Pending | |
| TF1+ | | Pending | Pending | Pending | |
| YouTube / yt-dlp | | Pending | Pending | Pending | |

Link each failure to its provider issue or PR with a sanitized error and
the failing step. Distinguish access restrictions, expired samples, tool
failures and parser errors. Pending, skipped and blocked checks remain
open for the release decision. Record any explicit waiver in #344.
