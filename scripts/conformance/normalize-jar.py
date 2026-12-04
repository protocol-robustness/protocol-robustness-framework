#!/usr/bin/env python3
"""Rewrite a built JAR with stable ZIP metadata for artifact hashing."""

from datetime import datetime, timezone
import os
from pathlib import Path
import sys
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


def main():
    if len(sys.argv) != 2:
        raise SystemExit("usage: normalize-jar.py JAR")

    jar_path = Path(sys.argv[1])
    epoch = int(os.environ.get(
        "SOURCE_DATE_EPOCH", str(int(datetime.now(timezone.utc).timestamp()))
    ))
    timestamp = datetime.fromtimestamp(epoch, timezone.utc)
    # ZIP's DOS date fields support years 1980 through 2107.
    year = min(2107, max(1980, timestamp.year))
    zip_time = (year, timestamp.month, timestamp.day,
                timestamp.hour, timestamp.minute, timestamp.second // 2 * 2)
    normalized_path = jar_path.with_name(jar_path.name + ".normalized")

    with ZipFile(jar_path, "r") as source, ZipFile(
        normalized_path, "w", compression=ZIP_DEFLATED, compresslevel=9
    ) as target:
        for original in sorted(source.infolist(), key=lambda entry: entry.filename):
            if original.filename == ".git" or original.filename.startswith(".git/"):
                continue
            info = ZipInfo(original.filename, date_time=zip_time)
            info.compress_type = original.compress_type
            info.external_attr = original.external_attr
            info.create_system = original.create_system
            info.extra = b""
            info.comment = b""
            target.writestr(info, source.read(original.filename), compress_type=info.compress_type,
                            compresslevel=9 if info.compress_type == ZIP_DEFLATED else None)

    os.replace(normalized_path, jar_path)


if __name__ == "__main__":
    main()
