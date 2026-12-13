# Local working directory

Optional setting for download and merge intermediates. Disabled by default
(blank / unset): Habitv writes temporary files under the final output path
as before.

When `localWorkingDirectory` is set under `downloadConfig` in
`configuration.xml`, Habitv:

1. Retries publication of a retained `.habitv-finished` recovery copy when
   present (no free-space gate for that path)
2. Checks free space on that local directory before starting a fresh download
3. Runs download and merge under the local directory
4. Copies only the finished file to the final destination (copy to a
   publication-owned partial name, size check, exclusive commit), then deletes
   the local copy

If the copy fails, the local finished file is kept and the error message
names both paths. A non-empty destination file is never overwritten: the
final commit uses a no-clobber primitive (hard link when possible, otherwise
an exclusive CREATE_NEW copy). An empty destination stub is claimed by
rename before replacement; if the claimed file is nonempty, it is restored
and publish refuses. Concurrent publications use distinct UUID-only partial
basenames in the destination directory so one publish cannot replace
another's verified bytes and long episode names cannot hit name-length
limits. Work-file keys combine a stable episode scope (plugin / category / id) with
a mirror of the final destination path (including Windows drive/volume
identity), so two episodes that resolve to the same output path do not share
`.tmp` or `.habitv-finished` recovery files. Incomplete downloads stay as
`.tmp` under the work directory; only a distinct `.habitv-finished` recovery
copy for that episode is retried on the next attempt. If local or partial
cleanup fails after a successful commit, the download still counts as
published and the retained path is logged.

See also [`configuration.md`](configuration.md) and
[`troubleshooting.md`](troubleshooting.md).