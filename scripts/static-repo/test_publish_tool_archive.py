"""Exercise the PowerShell publisher against a loopback tool source."""

import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import threading
import unittest
from zipfile import ZipFile


SCRIPT = Path(__file__).with_name("publish-repository-extras.ps1")
SHELLS = [s for s in ("powershell.exe", "pwsh") if shutil.which(s)]


@unittest.skipUnless(SHELLS, "PowerShell required")
class ToolArchiveTest(unittest.TestCase):
    def exercise(self, shell, scenario):
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            script = root / "scripts" / "static-repo" / SCRIPT.name
            script.parent.mkdir(parents=True)
            shutil.copyfile(SCRIPT, script)
            (root / "plugins").mkdir()
            (root / "plugins/pom.xml").write_text("<module>demo</module><module>other</module>")
            repo = root / "test repository"
            (repo / "com/dabi/habitv/demo").mkdir(parents=True)
            dest = repo / "tools/example/latest/example.zip"
            manifest = repo / "habitv-update-manifest.properties"
            requests = []

            class Handler(BaseHTTPRequestHandler):
                def do_GET(self):
                    requests.append(self.path)
                    if self.path == "/later.exe":
                        dest.write_bytes(b"replaced after verification")
                        self.send_error(404)
                        return
                    if scenario == "missing":
                        self.send_error(404)
                        return
                    if scenario == "race":
                        dest.parent.mkdir(parents=True, exist_ok=True)
                        dest.write_bytes(b"concurrent publication")
                    self.send_response(200)
                    self.end_headers()
                    self.wfile.write(b"first" if len(requests) == 1 else b"second")

                def log_message(self, *args):
                    pass

            def publish(*options):
                return subprocess.run(
                    [shell, "-NoProfile", "-NonInteractive", "-ExecutionPolicy",
                     "RemoteSigned", "-File", str(script),
                     "-RepositoryPath", str(repo), *options],
                    env={k: v for k, v in os.environ.items() if k.upper() != 'PSMODULEPATH'},
                    capture_output=True, text=True, errors="replace", timeout=45,
                )

            with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
                script.with_name("tool-sources.properties").write_text(
                    "example.type=url\nexample.version=latest\n"
                    f"example.url=http://127.0.0.1:{server.server_port}/example.exe\n"
                    "example.packagedExeName=example.exe\n"
                )
                thread = threading.Thread(target=server.serve_forever, daemon=True)
                thread.start()
                try:
                    if scenario == "retained":
                        script.with_name("tool-sources.properties").write_text(
                            "example.type=skip\nexample.note=manual\n"
                        )
                        old = repo / "tools/example/1.0/example.zip"
                        manual = repo / "tools/manual/2.0/manual.zip"
                        for archive in (old, manual):
                            archive.parent.mkdir(parents=True)
                            archive.write_bytes(archive.name.encode())
                        self.assertEqual(publish("-SkipToolDownloads").returncode, 0)
                        metadata = manifest.read_bytes()
                        approved = {path: path.read_bytes() for path in (old, manual)}
                        result = publish()
                        self.assertEqual(result.returncode, 0, result.stderr)
                        self.assertEqual(manifest.read_bytes(), metadata)
                        for path, content in approved.items():
                            self.assertEqual(path.read_bytes(), content)
                        for archive in (old, manual):
                            archive.write_bytes(b"modified")
                            self.assertNotEqual(publish().returncode, 0)
                            self.assertEqual(manifest.read_bytes(), metadata)
                            archive.write_bytes(approved[archive])
                        old.unlink()
                        self.assertNotEqual(publish().returncode, 0)
                        self.assertEqual(manifest.read_bytes(), metadata)
                        self.assertEqual(requests, [])
                    elif scenario == "missing":
                        result = publish()
                        self.assertEqual(result.returncode, 0, result.stderr)
                        self.assertEqual(requests, ["/example.exe"])
                        self.assertFalse(dest.parent.exists())
                        self.assertNotIn("tool|", manifest.read_text())
                        metadata = manifest.read_bytes()
                        dest.parent.mkdir(parents=True)
                        backup = dest.with_name("0-backup.zip")
                        backup.write_bytes(b"unrelated archive")
                        self.assertNotEqual(publish().returncode, 0)
                        self.assertEqual(manifest.read_bytes(), metadata)
                        self.assertFalse(dest.exists())
                    elif scenario == "race":
                        manifest.write_bytes(b"previous metadata")
                        result = publish()
                        self.assertEqual(requests, ["/example.exe"])
                        self.assertEqual(dest.read_bytes(), b"concurrent publication")
                        self.assertNotEqual(result.returncode, 0)
                        self.assertEqual(manifest.read_bytes(), b"previous metadata")
                    else:
                        result = publish()
                        self.assertEqual(result.returncode, 0, result.stderr)
                        with ZipFile(dest) as archive:
                            self.assertEqual(archive.namelist(), ["example.exe"])
                            self.assertEqual(archive.read("example.exe"), b"first")
                        original = dest.read_bytes()
                        metadata = manifest.read_bytes()
                        self.assertIn(hashlib.sha256(original).hexdigest().encode(), metadata)
                        result = publish()
                        self.assertEqual(result.returncode, 0, result.stderr)
                        self.assertEqual(dest.read_bytes(), original)
                        self.assertEqual(requests, ["/example.exe"])
                        backup = dest.with_name("0-backup.zip")
                        backup.write_bytes(b"unrelated archive")
                        self.assertNotEqual(publish().returncode, 0)
                        self.assertEqual(manifest.read_bytes(), metadata)
                        self.assertEqual(backup.read_bytes(), b"unrelated archive")
                        backup.unlink()
                        dest.write_bytes(b"unexpected change")
                        self.assertNotEqual(publish().returncode, 0)
                        self.assertEqual(dest.read_bytes(), b"unexpected change")
                        self.assertEqual(manifest.read_bytes(), metadata)
                        dest.write_bytes(original)
                        with script.with_name("tool-sources.properties").open("a") as source:
                            source.write(
                                "later.type=url\nlater.version=1.0\n"
                                f"later.url=http://127.0.0.1:{server.server_port}/later.exe\n"
                                "later.packagedExeName=later.exe\n"
                            )
                        self.assertNotEqual(publish().returncode, 0)
                        self.assertEqual(requests[-1], "/later.exe")
                        self.assertEqual(dest.read_bytes(), b"replaced after verification")
                        self.assertEqual(manifest.read_bytes(), metadata)
                    self.assertEqual(list(dest.parent.glob("*.tmp")), [])
                finally:
                    server.shutdown()
                    thread.join()

    def test_missing_optional_download(self):
        for shell in SHELLS:
            with self.subTest(shell=shell):
                self.exercise(shell, "missing")

    def test_retained_archives(self):
        for shell in SHELLS:
            with self.subTest(shell=shell):
                self.exercise(shell, "retained")

    def test_existing_archive(self):
        for shell in SHELLS:
            with self.subTest(shell=shell):
                self.exercise(shell, "existing")

    def test_concurrent_publication(self):
        for shell in SHELLS:
            with self.subTest(shell=shell):
                self.exercise(shell, "race")


if __name__ == "__main__":
    unittest.main()
