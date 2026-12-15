#!/usr/bin/env python3
"""Read-only Git worktree triage. Does not fetch, modify, or remove anything."""
import argparse
import os
import subprocess


def git(path, *args, check=True):
    return subprocess.run(
        ["git", "--no-optional-locks", "-C", path, *args],
        stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=check,
        env={**os.environ, "GIT_OPTIONAL_LOCKS": "0"},
    )


def worktrees(data):
    row = {}
    for item in data.decode(errors="surrogateescape").split("\0"):
        if not item:
            if row:
                yield row
                row = {}
            continue
        key, _, value = item.partition(" ")
        row[key] = value
    if row:
        yield row


def classify(repo, base, row):
    path = row["worktree"]
    if "prunable" in row or "locked" in row or "bare" in row:
        return "PROTECTED_OR_UNAVAILABLE"
    if not os.path.isdir(path) or "HEAD" not in row:
        return "UNAVAILABLE"
    st = git(path, "status", "--porcelain=v1", "--untracked-files=normal",
             "--ignored=matching", check=False)
    ancestor = git(repo, "merge-base", "--is-ancestor", row["HEAD"], base, check=False)
    if st.returncode or ancestor.returncode not in (0, 1):
        return "UNVERIFIED"
    changes = st.stdout.splitlines()
    if any(not entry.startswith(b"!! ") for entry in changes):
        return "PRESERVE_LOCAL_CHANGES"
    if ancestor.returncode:
        return "PRESERVE_UNMERGED_HISTORY"
    if changes:
        return "INSPECT_IGNORED_FILES"
    if os.path.realpath(repo) == os.path.realpath(path):
        return "CURRENT_CHECKOUT"
    return "REVIEW_FOR_RETIREMENT"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", default=".", help="repository on this computer")
    parser.add_argument("--base", default="origin/main", help="locally fetched base; not fetched by this script")
    args = parser.parse_args()
    root = git(args.repo, "rev-parse", "--show-toplevel").stdout.decode().strip()
    base = git(root, "rev-parse", "--verify", f"{args.base}^{{commit}}").stdout.decode().strip()
    print(f"BASE\t{args.base}\t{base}")
    print("DISPOSITION\tHEAD\tBRANCH\tWORKTREE")
    rows = worktrees(git(root, "worktree", "list", "--porcelain", "-z").stdout)
    for row in rows:
        state = classify(root, base, row)
        branch = row.get("branch", "(detached)").removeprefix("refs/heads/")
        print(f"{state}\t{row.get('HEAD', '')}\t{branch}\t{row['worktree']}")


if __name__ == "__main__":
    main()
