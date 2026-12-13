#!/usr/bin/env python3
"""Report policy ownership/provenance and fail on unsafe PR CI configuration.

Fingerprints are review evidence only; GitHub rulesets must enforce approval.
"""

from __future__ import annotations

import argparse
import fnmatch
import hashlib
import os
import re
import sys
from pathlib import Path


TARGETS = ("main", "codex/community-integration")
OWNER = "@lmurugu"
CORE_WORKFLOWS = (
    ".github/workflows/android.yml",
    ".github/workflows/backend.yml",
    ".github/workflows/codeql.yml",
)
POLICY_FILES = (
    ".github/CODEOWNERS",
    "AGENTS.md",
    "CLAUDE.md",
    "SECURITY_REDTEAM.md",
)
OPTIONAL_WORKFLOWS = (
    ".github/workflows/r9-emulator-validation.yml",
    ".github/workflows/r9-policy-integrity.yml",
)
CHECKER_FILES = (
    "scripts/ci/r9_policy_integrity.py",
    "scripts/ci/test_r9_policy_integrity.py",
)


def _event_block(text: str, event: str) -> str:
    match = re.search(rf"(?m)^  {re.escape(event)}:\s*$", text)
    if not match:
        return ""
    rest = text[match.end() :]
    end = re.search(r"(?m)^  [A-Za-z0-9_-]+:\s*$", rest)
    return rest[: end.start()] if end else rest


def _job_block(text: str, job: str) -> str:
    match = re.search(rf"(?m)^  {re.escape(job)}:\s*$", text)
    if not match:
        return ""
    rest = text[match.end() :]
    end = re.search(r"(?m)^  [A-Za-z0-9_-]+:\s*$", rest)
    return rest[: end.start()] if end else rest


def _codeowners_entries(text: str) -> list[tuple[str, tuple[str, ...]]]:
    entries = []
    for raw in text.splitlines():
        line = raw.split("#", 1)[0].strip()
        fields = line.split()
        if len(fields) >= 2:
            entries.append((fields[0], tuple(fields[1:])))
    return entries


def _owners_for(entries: list[tuple[str, tuple[str, ...]]], path: str) -> tuple[str, ...]:
    owners: tuple[str, ...] = ()
    for pattern, rule_owners in entries:
        normalized = pattern.lstrip("/")
        if normalized == "*" or fnmatch.fnmatchcase(path, normalized):
            owners = rule_owners
    return owners


def _pinned_actions(text: str, path: str) -> list[str]:
    errors = []
    for match in re.finditer(r"(?m)^\s*(?:-\s*)?uses:\s*([^\s#]+)", text):
        line_number = text.count("\n", 0, match.start()) + 1
        action = match.group(1)
        if action.startswith("./"):
            continue
        if action.startswith("docker://"):
            if "@sha256:" not in action:
                errors.append(f"{path}: unpinned container action at uses line {line_number}")
            continue
        if "@" not in action or not re.search(r"@[0-9a-fA-F]{40}$", action):
            errors.append(f"{path}: action is not pinned to a full commit SHA")
    return errors


def validate_repo(
    root: Path, target_branch: str | None = None
) -> tuple[list[str], list[str], list[tuple[str, str]]]:
    errors: list[str] = []
    info: list[str] = []
    fingerprints: list[tuple[str, str]] = []
    if target_branch is not None and target_branch not in TARGETS:
        return [f"unsupported protected target branch: {target_branch}"], info, fingerprints
    targets = TARGETS if target_branch is None else (target_branch,)

    codeowners_path = root / ".github/CODEOWNERS"
    if not codeowners_path.is_file():
        return [".github/CODEOWNERS is missing"], info, fingerprints
    entries = _codeowners_entries(codeowners_path.read_text(encoding="utf-8"))
    if not entries:
        errors.append(".github/CODEOWNERS has no owner rules")

    protected = list(POLICY_FILES)
    protected.extend(CHECKER_FILES)
    protected.extend(CORE_WORKFLOWS)
    protected.extend(OPTIONAL_WORKFLOWS)
    for relative in dict.fromkeys(protected):
        path = root / relative
        if not path.is_file():
            if (
                relative in CORE_WORKFLOWS
                or relative in CHECKER_FILES
                or relative == ".github/CODEOWNERS"
            ):
                errors.append(f"required policy/CI file is missing: {relative}")
            continue
        owners = _owners_for(entries, relative)
        if OWNER not in owners:
            errors.append(f"{relative} is not covered by the independent owner rule {OWNER}")
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        fingerprints.append((relative, digest))

    for relative in CORE_WORKFLOWS:
        path = root / relative
        if not path.is_file():
            continue
        text = path.read_text(encoding="utf-8")
        for event in ("push", "pull_request"):
            block = _event_block(text, event)
            for target in targets:
                if target not in block:
                    errors.append(f"{relative} {event} trigger omits {target}")
            if relative != ".github/workflows/backend.yml" and re.search(
                r"(?m)^\s+paths:", block
            ):
                errors.append(f"{relative} {event} trigger is path-filtered")
        if not re.search(r"(?m)^permissions:\s*$", text):
            errors.append(f"{relative} has no explicit top-level permissions")
        if not re.search(r"(?m)^  contents:\s*read\s*$", text):
            errors.append(f"{relative} does not restrict contents permission to read")
        if re.search(r"(?mi)^\s*[^#\n]*write-all\b", text):
            errors.append(f"{relative} requests write-all permissions")
        errors.extend(_pinned_actions(text, relative))

    android_path = root / ".github/workflows/android.yml"
    if android_path.is_file():
        android = android_path.read_text(encoding="utf-8")
        screenshot = _job_block(android, "ui-screenshots")
        if not screenshot:
            if target_branch in (None, "codex/community-integration"):
                errors.append("integration Android workflow has no ui-screenshots artifact job")
        else:
            if re.search(r"(?m)^\s*contents:\s*write\s*$", screenshot):
                errors.append("ui-screenshots job has repository write permission")
            if "persist-credentials: false" not in screenshot:
                errors.append("ui-screenshots checkout does not disable persisted credentials")
            if not re.search(r"(?m)^\s*name:\s*ui-screenshots\s*$", screenshot):
                errors.append("ui-screenshots job does not keep the normal artifact")
        if "refs/ui-screenshots/latest" in android:
            errors.append("Android workflow writes the public screenshot ref")
        for job in ("database-instrumentation", "background-sync"):
            block = _job_block(android, job)
            if not block:
                errors.append(f"Android workflow is missing job {job}")
            elif re.search(r"(?m)^\s*continue-on-error:\s*true\s*$", block):
                errors.append(f"Android job {job} suppresses failures")

    emulator_workflow_path = root / ".github/workflows/r9-emulator-validation.yml"
    if emulator_workflow_path.is_file():
        text = emulator_workflow_path.read_text(encoding="utf-8")
        block = _event_block(text, "pull_request")
        if "codex/community-integration" not in block:
            errors.append("R9 emulator workflow does not report on integration pull requests")
        if re.search(r"(?m)^\s+paths:", block):
            errors.append("R9 emulator workflow is path-filtered")
        if not re.search(r"(?m)^  contents:\s*read\s*$", text):
            errors.append("R9 emulator workflow must use read-only contents permission")
        if re.search(r"(?mi)^\s*[^#\n]*write-all\b", text):
            errors.append("R9 emulator workflow requests write-all permissions")
        errors.extend(_pinned_actions(text, ".github/workflows/r9-emulator-validation.yml"))
    else:
        if target_branch in (None, "codex/community-integration"):
            info.append("R9 emulator workflow is absent; do not require its check until it is present.")

    policy_workflow_path = root / ".github/workflows/r9-policy-integrity.yml"
    if policy_workflow_path.is_file():
        text = policy_workflow_path.read_text(encoding="utf-8")
        for event in ("push", "pull_request"):
            block = _event_block(text, event)
            for target in TARGETS:
                if target not in block:
                    errors.append(f"R9 policy workflow {event} trigger omits {target}")
            if re.search(r"(?m)^\s+paths:", block):
                errors.append(f"R9 policy workflow {event} trigger is path-filtered")
        if not re.search(r"(?m)^  contents:\s*read\s*$", text):
            errors.append("R9 policy workflow must use read-only contents permission")
        if re.search(r"(?mi)^\s*[^#\n]*write-all\b", text):
            errors.append("R9 policy workflow requests write-all permissions")
        errors.extend(_pinned_actions(text, ".github/workflows/r9-policy-integrity.yml"))

    backend_path = root / ".github/workflows/backend.yml"
    if backend_path.is_file() and re.search(
        r"(?m)^\s+paths:", _event_block(backend_path.read_text(encoding="utf-8"), "pull_request")
    ):
        info.append("Backend is path-filtered; do not require it as an unconditional check.")

    return errors, info, fingerprints


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo-root", type=Path, default=Path.cwd())
    parser.add_argument("--target-branch", choices=TARGETS)
    args = parser.parse_args()
    root = args.repo_root.resolve()
    env_target = os.environ.get("GITHUB_BASE_REF") or os.environ.get("GITHUB_REF_NAME")
    target_branch = args.target_branch or env_target or None
    errors, info, fingerprints = validate_repo(root, target_branch)
    print("R9 policy/CI provenance check")
    print(f"repo_root={root}")
    print(f"target_branch={target_branch or 'both'}")
    for name in ("GITHUB_EVENT_NAME", "GITHUB_BASE_REF", "GITHUB_HEAD_REF", "GITHUB_SHA"):
        value = os.environ.get(name)
        if value:
            print(f"{name.lower()}={value.replace(chr(10), ' ').replace(chr(13), ' ')}")
    for relative, digest in fingerprints:
        print(f"sha256 {relative} {digest}")
    for message in info:
        print(f"INFO: {message}")
    for message in errors:
        print(f"FAIL: {message}")
    if errors:
        return 1
    print("PASS: policy ownership, workflow triggers, permissions, pins, and screenshot/emulator gates")
    return 0


if __name__ == "__main__":
    sys.exit(main())
