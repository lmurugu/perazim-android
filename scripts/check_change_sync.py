#!/usr/bin/env python3
"""Require a scoped Markdown change record for product changes."""
import argparse
from pathlib import PurePosixPath
import re
import subprocess
import sys

MAIN, GUEST = "Main", "Guest"
RECORD = re.compile(r"docs/changes/[a-z0-9][a-z0-9-]*\.md")
SHARED = ("src/main/", "src/debug/", "gradle/")
MAIN_ONLY = ("server/src/", "server/migrations/", "cloudflare/", "relay/")
GUEST_ONLY = ("src/offlineGuest/", "src/guest/")
BUILD = {"build.gradle", "build.gradle.kts", "settings.gradle",
         "settings.gradle.kts", "gradle.properties", "gradlew"}


def needed(files):
    editions = set()
    for f in files:
        if f in BUILD or f.startswith(SHARED):
            editions.update((MAIN, GUEST))
        elif f.startswith(MAIN_ONLY) or f in {"server/package.json", "server/package-lock.json"}:
            editions.add(MAIN)
        elif f.startswith(GUEST_ONLY):
            editions.add(GUEST)
    return editions


def covers(text):
    match = re.search(r"^Editions:\s*([^\r\n]+)\s*$", text, re.M)
    if not match:
        return set()
    editions = {s.strip() for s in match.group(1).split(",")}
    if not editions or editions - {MAIN, GUEST}:
        return set()
    if not re.search(r"^Change:\s+\S[^\r\n]*$", text, re.M):
        return set()
    if not re.search(r"^Verification:\s+\S[^\r\n]*$", text, re.M):
        return set()
    return editions


def git(*args):
    return subprocess.check_output(["git", *args])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base")
    parser.add_argument("head")
    args = parser.parse_args()
    for obj in (args.base, args.head):
        if not re.fullmatch(r"[0-9a-f]{40}", obj):
            parser.error("provide full base and head commit SHA-1s")
    base = git("merge-base", args.base, args.head).decode().strip()
    # Treat renames as delete/add so both old and new product scopes are checked.
    names = git("diff", "--name-only", "--no-renames", "-z", base, args.head)
    files = [s.decode() for s in names.split(b"\0") if s]
    required = needed(files)
    if not required:
        print("No product changes require a release change record.")
        return 0
    found = set()
    for f in files:
        if not RECORD.fullmatch(f) or PurePosixPath(f).name == "readme.md":
            continue
        try:
            data = git("show", f"{args.head}:{f}").decode()
        except subprocess.CalledProcessError:
            continue
        # An unchanged record copied or renamed from the base is not new evidence.
        prior = subprocess.run(["git", "show", f"{base}:{f}"], stdout=subprocess.PIPE,
                               stderr=subprocess.DEVNULL, check=False)
        scope = covers(data)
        if prior.returncode == 0 and data == prior.stdout.decode():
            continue
        found.update(scope)
    if missing := required - found:
        print("Change record missing for: " + ", ".join(sorted(missing)), file=sys.stderr)
        print("Add/update docs/changes/<change>.md with Editions, Change, and Verification.", file=sys.stderr)
        return 1
    print("Change record covers: " + ", ".join(sorted(required)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
