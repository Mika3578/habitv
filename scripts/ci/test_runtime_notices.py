"""Regression checks for the runtime notice verifier."""

import os
from pathlib import Path
import runpy
import tempfile
import unittest
from zipfile import ZipFile


class RuntimeNoticeTest(unittest.TestCase):
    def test_istack_release_documents(self):
        verify = runpy.run_path(str(Path(__file__).with_name("verify-runtime-notices.py")))["verify"]
        coordinate = "com/sun/istack/istack-commons-runtime/4.1.3"
        documents = Path(__file__).resolve().parents[2] / "application/notices" / coordinate
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve()
            repo = root / "repo"
            target = root / "application/demo/target"
            target.mkdir(parents=True)
            dep = repo / coordinate / "istack-commons-runtime-4.1.3.jar"
            dep.parent.mkdir(parents=True)
            with ZipFile(dep, "w") as source:
                source.writestr("Example.class", b"code")
            (target / "runtime-classpath.txt").write_text(str(dep), encoding="utf-8")
            prefix = f"META-INF/third-party/{coordinate}/"
            for case in ("valid", "missing", "changed", "stale"):
                with self.subTest(case=case):
                    with ZipFile(target / "demo.jar", "w") as jar:
                        jar.writestr(prefix + "NOTICE.md", (documents / "NOTICE.md").read_bytes())
                        if case != "missing":
                            data = (documents / "LICENSE.md").read_bytes()
                            jar.writestr(prefix + "LICENSE.md", b"altered" if case == "changed" else data)
                        if case == "stale":
                            jar.writestr(prefix.replace("4.1.3", "4.1.2") + "NOTICE.md", b"old")
                    if case == "valid":
                        verify("demo", "demo.jar", repo, root)
                    else:
                        with self.assertRaisesRegex(ValueError, "changed document|missing or stale"):
                            verify("demo", "demo.jar", repo, root)

    def test_apache_notices(self):
        verify = runpy.run_path(str(Path(__file__).with_name("verify-runtime-notices.py")))["verify"]
        coordinates = (
            "rome/rome/1.0",
            "com/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava",
            "org/jspecify/jspecify/1.0.1",
            "com/google/errorprone/error_prone_annotations/2.52.0",
            "com/google/j2objc/j2objc-annotations/3.1",
        )
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve()
            repo = root / "repo"
            target = root / "application/demo/target"
            target.mkdir(parents=True)
            dependencies = []
            resources = {}
            for coordinate in coordinates:
                dep = repo / coordinate / "dependency.jar"
                dep.parent.mkdir(parents=True)
                with ZipFile(dep, "w") as source:
                    source.writestr("Example.class", b"code")
                dependencies.append(str(dep))
                documents = Path(__file__).resolve().parents[2] / "application/notices" / coordinate
                for name in ("NOTICE.md", "LICENSE.md"):
                    resources[f"META-INF/third-party/{coordinate}/{name}"] = (documents / name).read_bytes()
            (target / "runtime-classpath.txt").write_text(os.pathsep.join(dependencies), encoding="utf-8")
            for omitted in (None, *resources):
                with self.subTest(omitted=omitted):
                    with ZipFile(target / "demo.jar", "w") as jar:
                        for path, data in resources.items():
                            if path != omitted:
                                jar.writestr(path, data)
                    if omitted is None:
                        verify("demo", "demo.jar", repo, root)
                    else:
                        with self.assertRaisesRegex(ValueError, "missing or stale"):
                            verify("demo", "demo.jar", repo, root)

    def test_openjfx_notices(self):
        verify = runpy.run_path(str(Path(__file__).with_name("verify-runtime-notices.py")))["verify"]
        version = "21.0.13.1"
        documents = Path(__file__).resolve().parents[2] / "application/habiTv/notices/openjfx" / version
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve()
            repo = root / "repo"
            target = root / "application/habiTv/target"
            target.mkdir(parents=True)
            dependencies = []
            for module in ("base", "graphics", "controls", "fxml"):
                folder = repo / "org/openjfx" / f"javafx-{module}" / version
                folder.mkdir(parents=True)
                for suffix in ("", "-linux"):
                    dep = folder / f"javafx-{module}-{version}{suffix}.jar"
                    with ZipFile(dep, "w") as source:
                        if suffix:
                            source.writestr("module-info.class", b"module")
                    dependencies.append(str(dep))
            classpath = target / "runtime-classpath.txt"
            paths = sorted(documents.iterdir())
            self.assertEqual(len(paths), 5)
            for case in ("valid", "missing", "altered", "missing-module", "no-platform",
                         "wrong-version", "stale-version"):
                with self.subTest(case=case):
                    entries = list(dependencies)
                    if case == "missing-module":
                        entries = entries[:-2]
                    if case == "no-platform":
                        entries.pop()
                    if case == "wrong-version":
                        other = repo / "org/openjfx/javafx-base/21.0.12/javafx-base-21.0.12-linux.jar"
                        other.parent.mkdir(parents=True)
                        with ZipFile(other, "w") as source:
                            source.writestr("module-info.class", b"module")
                        # Keep all expected modules so only the version check can reject the extra JAR.
                        entries.append(str(other))
                    classpath.write_text(os.pathsep.join(entries), encoding="utf-8")
                    with ZipFile(target / "app.jar", "w") as jar:
                        if case == "stale-version":
                            jar.writestr("META-INF/third-party/openjfx/21.0.12/LICENSE", b"old")
                        for path in paths:
                            if case == "missing" and path.name == "jpeg_fx.md":
                                continue
                            data = path.read_bytes()
                            if case == "altered" and path.name == "LICENSE":
                                data += b"modified"
                            jar.writestr(f"META-INF/third-party/openjfx/{version}/{path.name}", data)
                    if case == "valid":
                        verify("habiTv", "app.jar", repo, root)
                    else:
                        reason = {
                            "wrong-version": "Unexpected OpenJFX dependency",
                            "stale-version": "missing or stale notices",
                            "missing": "missing or stale notices",
                            "altered": "changed document",
                            "missing-module": "Missing OpenJFX modules",
                            "no-platform": "Missing OpenJFX modules",
                        }[case]
                        with self.assertRaisesRegex(ValueError, reason):
                            verify("habiTv", "app.jar", repo, root)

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
