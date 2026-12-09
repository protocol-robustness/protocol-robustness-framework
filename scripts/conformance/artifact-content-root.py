#!/usr/bin/env python3
"""Hash JAR entry names and contents, independent of ZIP metadata/compression."""

import hashlib
from pathlib import Path
import sys
from zipfile import ZipFile


def artifact_content_root(path):
    digest = hashlib.sha256()
    digest.update(b"prf-jar-content-root.v1\x00")
    with ZipFile(path, "r") as archive:
        entries = sorted(archive.infolist(), key=lambda entry: entry.filename)
        names = [entry.filename for entry in entries]
        if len(names) != len(set(names)):
            raise ValueError("JAR contains duplicate entry names")
        for entry in entries:
            name = entry.filename.encode("utf-8")
            content_hash = hashlib.sha256(archive.read(entry)).digest()
            content_size = entry.file_size.to_bytes(8, "big")
            digest.update(name)
            digest.update(b"\x00")
            digest.update(content_size)
            digest.update(content_hash)
    return digest.hexdigest()


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: artifact-content-root.py JAR")
    print(artifact_content_root(Path(sys.argv[1])))


if __name__ == "__main__":
    main()
