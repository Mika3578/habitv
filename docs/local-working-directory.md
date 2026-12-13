# Local working directory

Optional setting for download and merge intermediates. Disabled by default
(blank / unset): Habitv writes temporary files under the final output path
as before.

When `localWorkingDirectory` is set under `downloadConfig` in
`configuration.xml`, Habitv:

1. Checks free space on that local directory before starting a download
2. Runs download and merge under the local directory
3. Copies only the finished file to the final destination (copy to a
   partial name, size check, rename), then deletes the local copy

If the copy fails, the local finished file is kept and the error message
names both paths. A non-empty destination file is never overwritten: the
final commit uses a no-clobber primitive (hard link when possible, otherwise
a create-without-replace copy). If local cleanup fails after a successful
commit, the download still counts as published and the retained local path is
logged.

See also [`configuration.md`](configuration.md) and
[`troubleshooting.md`](troubleshooting.md).
