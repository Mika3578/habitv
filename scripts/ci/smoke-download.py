"""Run an installed HabiTV launcher against a loopback-only download fixture."""
import argparse
import io
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import threading
import time
import wave
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


def fixture():
    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as stream:
        stream.setparams((1, 2, 8000, 0, "NONE", ""))
        stream.writeframes(bytes(16000))
    return buffer.getvalue()


class FixtureServer(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path != "/sample.wav":
            self.send_error(404)
            return
        # The console resolves the page title before handing the URL to curl.
        transfer = "MSIE 9.0" in self.headers.get("User-Agent", "")
        data = fixture() if transfer else b"<html><title>Offline sample</title></html>"
        self.send_response(200)
        self.send_header("Content-Type", "audio/wav" if transfer else "text/html")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def smoke(command, plugin, home):
    app = home / "habitv"
    (app / "plugins").mkdir(parents=True)
    (app / "bin").mkdir()
    shutil.copy2(plugin, app / "plugins")
    if os.name == "nt":
        shutil.copy2(shutil.which("curl.exe"), app / "bin" / "curl.exe")
    env = os.environ.copy()
    # Tool updates ignore the JAR flag. Route them to this fixture, which
    # returns 404 for every update request in the temporary profile.
    env["JAVA_TOOL_OPTIONS"] = f'"-Duser.home={home}" -Dhabitv.update.enabled=false '
    with ThreadingHTTPServer(("127.0.0.1", 0), FixtureServer) as server:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        env["JAVA_TOOL_OPTIONS"] += f"-Dhabitv.update.url=http://127.0.0.1:{server.server_port}/"
        url = f"http://127.0.0.1:{server.server_port}/sample.wav"
        with subprocess.Popen([*command, url], cwd=home, env=env) as process:
            try:
                for _ in range(120):
                    files = list((home / "Downloads").rglob("*.mp4"))
                    matched = any(f.read_bytes() == fixture() for f in files)
                    status = process.poll()
                    if status not in (None, 0):
                        raise RuntimeError(f"Launcher failed with status {status}")
                    if matched:
                        status = process.wait(timeout=30)
                        if status != 0:
                            raise RuntimeError(f"Launcher exited after download with status {status}")
                        print("Verified local curl download byte for byte and clean exit")
                        return
                    if status is not None:
                        break
                    time.sleep(0.5)
                raise RuntimeError("No matching finished transfer")
            finally:
                if process.poll() is None:
                    process.terminate()
                    process.wait(timeout=10)
                server.shutdown()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("plugin", type=Path)
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="habitv-smoke-") as directory:
        smoke(args.command, args.plugin, Path(directory))
