#!/usr/bin/env python3
"""Verify an encrypted uploads backup and unpack it into a new private directory."""

import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile


def restore(archive: Path, identity: Path, destination: Path) -> None:
    if destination.exists() or destination.is_symlink():
        raise SystemExit("Choose a new directory outside the live uploads path")
    checksum = Path(str(archive) + ".sha256").read_text().strip()
    with archive.open("rb") as source:
        digest = hashlib.file_digest(source, "sha256").hexdigest()
    if checksum != f"{digest}  {archive.name}":
        raise SystemExit("Checksum mismatch")

    # Authenticate the complete archive before publishing any file. Never follow
    # paths, links or ownership metadata supplied by the archive.
    with tempfile.TemporaryDirectory(dir=destination.parent) as scratch:
        staging = Path(scratch) / "uploads"
        staging.mkdir(mode=0o700)
        plain = Path(scratch) / "uploads.tgz"
        subprocess.run(["age", "-d", "-i", identity, "-o", plain, archive], check=True)
        with tarfile.open(plain, "r:gz") as backup:
            for entry in backup:
                if entry.isdir() and entry.name in (".", "./"):
                    continue
                name = entry.name.removeprefix("./")
                if not entry.isreg() or name in ("", ".", "..") or "/" in name:
                    raise SystemExit("Unexpected entry in uploads archive")
                with backup.extractfile(entry) as src, (staging / name).open("xb") as dst:
                    shutil.copyfileobj(src, dst)
        staging.rename(destination)


if __name__ == "__main__":
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("identity", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    restore(args.archive, args.identity, args.destination)
