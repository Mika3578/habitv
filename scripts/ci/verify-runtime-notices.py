"""Verify bundled notice bytes for the shaded JARs after a clean reactor build."""

import argparse
import os
import re
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
PREFIX = "META-INF/third-party/"
DOCUMENT = re.compile(r"(license|licence|notice|copyright|copying|third.party)", re.I)


def verify(module, pattern, repository, root=ROOT):
    target = root / "application" / module / "target"
    jar, = [p for p in target.glob(pattern) if not p.name.endswith("-shaded.jar")]
    classpath = (target / "runtime-classpath.txt").read_text(encoding="utf-8").strip()
    expected = {}
    uncovered = []
    for entry in classpath.split(os.pathsep):
        dependency = Path(entry).resolve()
        if dependency.is_relative_to(root) and dependency.parent.name == "target":
            continue  # Reactor output
        relative = dependency.relative_to(repository).parent.as_posix()
        if relative.startswith(("org/openjfx/", "com/dabi/habitv/")):
            continue  # Separate platform modules and internal dependencies
        with ZipFile(dependency) as source:
            names = [name for name in source.namelist()
                     if DOCUMENT.search(name.split("/")[-1]) and not name.endswith(".class")]
            if not names:
                uncovered.append(dependency.name)
            for name in names:
                path = f"{PREFIX}{relative}/{name}"
                data = source.read(name)
                if expected.setdefault(path, data) != data:
                    raise ValueError(f"Conflicting source documents at {path}")
    if not expected:
        raise ValueError(f"No source notices found for {module}")
    with ZipFile(jar) as output:
        actual = {name for name in output.namelist()
                  if name.startswith(PREFIX) and not name.endswith("/")}
        if actual != expected.keys():
            raise ValueError(f"{module} missing or stale notices: {sorted(actual ^ expected.keys())}")
        for path, data in expected.items():
            if output.read(path) != data:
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
