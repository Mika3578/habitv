"""Regression checks for the runtime notice verifier."""

from pathlib import Path
import runpy
import tempfile
import unittest
from zipfile import ZipFile


class RuntimeNoticeTest(unittest.TestCase):
    def test_prefixed_license(self):
        verify = runpy.run_path(str(Path(__file__).with_name("verify-runtime-notices.py")))["verify"]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve()
            repo = root / "repo"
            target = root / "application/demo/target"
            target.mkdir(parents=True)
            dep = repo / "group/artifact/1/artifact-1.jar"
            dep.parent.mkdir(parents=True)
            path = "META-INF/FastDoubleParser-ThirdParty-LICENSE"
            prefix = "META-INF/third-party/group/artifact/1/"
            with ZipFile(dep, "w") as source:
                source.writestr("META-INF/LICENSE", b"primary")
                source.writestr(path, b"additional")
                source.writestr("META-INF/Licenses/legal.txt", b"nested")
            (target / "runtime-classpath.txt").write_text(str(dep), encoding="utf-8")
            for case in ("missing", "changed", "stale", "valid"):
                with self.subTest(case=case):
                    with ZipFile(target / "demo.jar", "w") as jar:
                        jar.writestr(prefix + "META-INF/LICENSE", b"primary")
                        jar.writestr(prefix + "META-INF/Licenses/legal.txt", b"nested")
                        if case != "missing":
                            jar.writestr(prefix + path, b"wrong" if case == "changed" else b"additional")
                        if case == "stale":
                            jar.writestr(prefix + "META-INF/old-LICENSE", b"obsolete")
                    if case == "valid":
                        verify("demo", "demo.jar", repo, root)
                    else:
                        with self.assertRaisesRegex(ValueError, "changed document|missing or stale"):
                            verify("demo", "demo.jar", repo, root)


if __name__ == "__main__":
    unittest.main()
