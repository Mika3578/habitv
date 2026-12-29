"""Verify bundled notice bytes for the shaded JARs after a clean reactor build."""

import argparse
from hashlib import sha256
import os
import re
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
PREFIX = "META-INF/third-party/"
DOCUMENT = re.compile(r"(license|licence|notice|copyright|copying|third.party)", re.I)


OPENJFX_VERSION = "21.0.13.1"
OPENJFX_MODULES = {"javafx-base", "javafx-controls", "javafx-fxml", "javafx-graphics"}
OPENJFX_DOCUMENTS = {
    "LICENSE": "4b9abebc4338048a7c2dc184e9f800deb349366bdf28eb23c2677a77b4c87726",
    "ADDITIONAL_LICENSE_INFO": "a69bce275ba7a3570af6579cb0f55682cd75fedfcd49e0e8e9022270c447c916",
    "ASSEMBLY_EXCEPTION": "a44eb7b5caf5534c6ef536b21edb40b4d6babf91bf97d9d45596868618b2c6fb",
    "jpeg_fx.md": "4d8164326adbb7c6a3dbb65b1979962915e4b6f67eb5885409c80a3f350b322a",
    "mesa3d.md": "63f4e6f75caebbccb95d903fb43e46ac7111b3624d0a34f146b276d7d9e7b152",
}

APACHE_2 = "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30"
SUPPLEMENTAL = {
    "rome/rome/1.0": {
        "LICENSE.md": APACHE_2,
        "NOTICE.md": "d19237d1f7e8b3629f006b85658a561fdf397848801ad24d60456622bd3415fe",
    },
    "com/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava": {
        "LICENSE.md": APACHE_2,
        "NOTICE.md": "db4ded2a808e844b304836204ada37927db1cb51327f1c63e83eade61d3a8c8b",
    },
    "org/jspecify/jspecify/1.0.1": {
        "LICENSE.md": APACHE_2,
        "NOTICE.md": "c3d3c063c6dbe20dc2a6c1ac6496e018b67bfae4ebdb8dcf08797cde1fa1b1b8",
    },
    "com/google/errorprone/error_prone_annotations/2.52.0": {
        "LICENSE.md": APACHE_2,
        "NOTICE.md": "2905321639592106c36696125b1482b02d02d05100903fbfe04e916f8490851e",
    },
    "com/google/j2objc/j2objc-annotations/3.1": {
        "LICENSE.md": APACHE_2,
        "NOTICE.md": "b3ac710c2fab5f222756963422558d71d6acadd9270828cd520a285b17aa988c",
    },
    # Upstream tag 4.1.3, commit ba851e96f522abfdd38bd92179c1877aaad716ba.
    "com/sun/istack/istack-commons-runtime/4.1.3": {
        "LICENSE.md": "525447f3da8d1e96f48760714de8b27fbc5c5452b5283c9d74dfde810d95f30a",
        "NOTICE.md": "47c2e638db178ecd17f586cc2ec464f4c886b2354b619b839d6b80d4ed0a1807",
    },
}


def verify(module, pattern, repository, root=ROOT):
    target = root / "application" / module / "target"
    jar, = [p for p in target.glob(pattern) if not p.name.endswith("-shaded.jar")]
    classpath = (target / "runtime-classpath.txt").read_text(encoding="utf-8").strip()
    expected = {}
    uncovered = []
    platform_modules = set()
    for entry in classpath.split(os.pathsep):
        dependency = Path(entry).resolve()
        if dependency.is_relative_to(root) and dependency.parent.name == "target":
            continue  # Reactor output
        relative = dependency.relative_to(repository).parent.as_posix()
        if relative.startswith("com/dabi/habitv/"):
            continue
        if relative.startswith("org/openjfx/"):
            artifact = dependency.parent.parent.name
            if (module != "habiTv" or dependency.parent.name != OPENJFX_VERSION
                    or artifact not in OPENJFX_MODULES):
                raise ValueError(f"Unexpected OpenJFX dependency: {relative}")
            with ZipFile(dependency) as source:
                # The unclassified Maven placeholders have no module descriptor.
                if "module-info.class" in source.namelist():
                    platform_modules.add(artifact)
            continue
        with ZipFile(dependency) as source:
            names = [name for name in source.namelist()
                     if DOCUMENT.search(name) and not name.endswith(("/", ".class"))]
            extra = SUPPLEMENTAL.get(relative, {})
            for name, digest in extra.items():
                expected[f"{PREFIX}{relative}/{name}"] = digest
            if not names and not extra:
                uncovered.append(dependency.name)
            for name in names:
                path = f"{PREFIX}{relative}/{name}"
                data = sha256(source.read(name)).hexdigest()
                if expected.setdefault(path, data) != data:
                    raise ValueError(f"Conflicting source documents at {path}")
    if module == "habiTv":
        if platform_modules != OPENJFX_MODULES:
            raise ValueError(f"Missing OpenJFX modules: {sorted(OPENJFX_MODULES - platform_modules)}")
        for name, digest in OPENJFX_DOCUMENTS.items():
            expected[f"{PREFIX}openjfx/{OPENJFX_VERSION}/{name}"] = digest
    if not expected:
        raise ValueError(f"No source notices found for {module}")
    with ZipFile(jar) as output:
        actual = {name for name in output.namelist()
                  if name.startswith(PREFIX) and not name.endswith("/")}
        if actual != expected.keys():
            raise ValueError(f"{module} missing or stale notices: {sorted(actual ^ expected.keys())}")
        for path, data in expected.items():
            if sha256(output.read(path)).hexdigest() != data:
                raise ValueError(f"{module} changed document: {path}")
    print(f"{module}: verified {len(expected)} documents")
    for name in sorted(uncovered):
        print(f"Manual review required (no embedded notice): {name}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", type=Path, default=Path.home() / ".m2" / "repository")
    repo = parser.parse_args().repository.resolve()
    verify("habiTv", "habiTv-*.jar", repo)
    verify("consoleView", "consoleView-*-all.jar", repo)
