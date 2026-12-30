"""Block Android release candidates that go backwards across update channels.

Ported from upstream moyingshi (beta 5a95f4add merge) and adapted to the
fork: package path maoyingshi, and release tags are date versions
(YYYY.MM.DD, YYYY.MM.DD-N) instead of upstream vX.Y.Z[-beta]-<timestamp>.
Both tag shapes are recognised so the guard keeps working if either
scheme is used. Not wired into fork CI yet; run manually before a
release that changes the Room version.
"""

import json
from pathlib import Path
import re
import subprocess


DATABASE = "app/src/main/java/com/github/maoyingshi/osc/tv/db/AppDatabase.java"
SCHEMAS = "app/schemas/com.github.maoyingshi.osc.tv.db.AppDatabase"
TAG = re.compile(r"v\d+\.\d+\.\d+-(beta-)?(\d{12})")
DATE_TAG = re.compile(r"(\d{4})\.(\d{2})\.(\d{2})(?:-(\d+))?")


def latest_releases(tags):
    newest = {}
    for tag in tags:
        match = TAG.fullmatch(tag)
        if match:
            channel, timestamp = match.groups()
            if channel not in newest or timestamp > newest[channel][-12:]:
                newest[channel] = tag
            continue
        match = DATE_TAG.fullmatch(tag)
        if match:
            year, month, day, suffix = match.groups()
            key = (year, month, day, int(suffix or 1))
            if "date" not in newest or key > newest["date"][0]:
                newest["date"] = (key, tag)
    return [value[-1] if isinstance(value, tuple) else value for value in newest.values()]


def read_schema(ref=None):
    def read(path):
        if ref is None:
            return Path(path).read_text(encoding="utf-8")
        return subprocess.check_output(["git", "show", f"{ref}:{path}"], text=True)

    try:
        source = read(DATABASE)
    except subprocess.CalledProcessError:
        # Releases before the package rename keep the upstream path.
        source = read(DATABASE.replace("com/github/maoyingshi/osc/tv", "com/fongmi/android/tv"))
    version = int(re.search(r"public static final int VERSION\s*=\s*(\d+);", source)[1])
    try:
        schema = json.loads(read(f"{SCHEMAS}/{version}.json"))["database"]
    except (FileNotFoundError, subprocess.CalledProcessError):
        # Releases before the checked-in 50/51/52 schemas: only the version
        # number can be compared, identity is unknown.
        return version, None
    if version != schema["version"] or not schema["identityHash"]:
        raise ValueError(f"Invalid Room schema for {ref or 'candidate'}: {version}")
    return version, schema["identityHash"]


def check_compatibility(candidate, released, tag):
    version, identity = candidate
    previous, previous_identity = released
    if version < previous:
        raise ValueError(f"Room downgrade from {tag}: {previous} -> {version}")
    if version == previous and identity and previous_identity and identity != previous_identity:
        raise ValueError(f"Room identity mismatch with {tag} at version {version}")


if __name__ == "__main__":
    current = read_schema()
    releases = subprocess.check_output(["git", "tag", "--list"], text=True)
    for release in latest_releases(releases.splitlines()):
        check_compatibility(current, read_schema(release), release)
    print(f"database_version={current[0]}")
