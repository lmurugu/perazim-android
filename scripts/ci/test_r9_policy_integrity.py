#!/usr/bin/env python3
"""Deterministic synthetic tests for the R9 policy/CI integrity check."""

from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).parent))

from r9_policy_integrity import validate_repo


PIN = "a" * 40
CORE_EVENT = """on:
  push:
    branches: [main, codex/community-integration]
  pull_request:
    branches: [main, codex/community-integration]
permissions:
  contents: read
"""
CORE_EVENT_MAIN = """on:
  push:
    branches: [main]
  pull_request:
    branches: [main]
permissions:
  contents: read
"""
ANDROID = CORE_EVENT + f"""jobs:
  ui-screenshots:
    name: UI screenshots (Robolectric)
    steps:
      - uses: actions/checkout@{PIN}
        with:
          persist-credentials: false
      - uses: actions/upload-artifact@{PIN}
        with:
          name: ui-screenshots
  database-instrumentation:
    name: database tests
    runs-on: ubuntu-latest
  background-sync:
    name: background sync
    runs-on: ubuntu-latest
"""
ANDROID_MAIN = CORE_EVENT_MAIN + """jobs:
  database-instrumentation:
    name: database tests
    runs-on: ubuntu-latest
  background-sync:
    name: background sync
    runs-on: ubuntu-latest
"""
POLICY_WORKFLOW = f"""name: R9 Policy Integrity
on:
  push:
    branches: [main, codex/community-integration]
  pull_request:
    branches: [main, codex/community-integration]
  workflow_dispatch:
permissions:
  contents: read
jobs:
  policy-integrity:
    name: R9 Policy Integrity
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@{PIN}
        with:
          persist-credentials: false
      - run: python3 scripts/ci/test_r9_policy_integrity.py
      - run: python3 scripts/ci/r9_policy_integrity.py
"""


class R9PolicyIntegrityTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="r9-policy-fixture-")
        self.root = Path(self.temp.name)
        (self.root / ".github/workflows").mkdir(parents=True)
        (self.root / "scripts/ci").mkdir(parents=True)
        (self.root / ".github/CODEOWNERS").write_text("* @lmurugu\n", encoding="utf-8")
        (self.root / ".github/workflows/android.yml").write_text(ANDROID, encoding="utf-8")
        (self.root / ".github/workflows/backend.yml").write_text(CORE_EVENT, encoding="utf-8")
        (self.root / ".github/workflows/codeql.yml").write_text(CORE_EVENT, encoding="utf-8")
        (self.root / "scripts/ci/r9_policy_integrity.py").write_text(
            "# synthetic policy checker fixture\n", encoding="utf-8"
        )
        (self.root / "scripts/ci/test_r9_policy_integrity.py").write_text(
            "# synthetic policy test fixture\n", encoding="utf-8"
        )
        (self.root / ".github/workflows/r9-emulator-validation.yml").write_text(
            "name: R9 Android emulator validation\n"
            "on:\n  pull_request:\n    branches: [codex/community-integration]\n"
            "permissions:\n  contents: read\n"
            f"jobs:\n  compile:\n    steps:\n      - uses: actions/checkout@{PIN}\n",
            encoding="utf-8",
        )
        (self.root / ".github/workflows/r9-policy-integrity.yml").write_text(
            POLICY_WORKFLOW, encoding="utf-8"
        )

    def tearDown(self):
        self.temp.cleanup()

    def test_accepts_read_only_always_reporting_fixture(self):
        errors, info, fingerprints = validate_repo(self.root)
        self.assertEqual([], errors)
        self.assertEqual([], info)
        self.assertTrue(any(path == ".github/CODEOWNERS" for path, _ in fingerprints))
        self.assertTrue(any(path == "scripts/ci/r9_policy_integrity.py" for path, _ in fingerprints))

    def test_rejects_missing_owner(self):
        (self.root / ".github/CODEOWNERS").write_text("* @publisher-bot\n", encoding="utf-8")
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("not covered" in error for error in errors))

    def test_rejects_missing_policy_checker(self):
        (self.root / "scripts/ci/r9_policy_integrity.py").unlink()
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("required policy/CI file is missing: scripts/ci/r9_policy_integrity.py" in error for error in errors))

    def test_rejects_public_screenshot_writer(self):
        path = self.root / ".github/workflows/android.yml"
        path.write_text(ANDROID + "  - run: git push HEAD:refs/ui-screenshots/latest\n", encoding="utf-8")
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("public screenshot ref" in error for error in errors))

    def test_rejects_screenshot_write_permission(self):
        path = self.root / ".github/workflows/android.yml"
        path.write_text(ANDROID.replace("  ui-screenshots:\n", "  ui-screenshots:\n    permissions:\n      contents: write\n"), encoding="utf-8")
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("repository write permission" in error for error in errors))

    def test_rejects_suppressed_emulator_failure(self):
        path = self.root / ".github/workflows/android.yml"
        path.write_text(ANDROID.replace("  database-instrumentation:\n", "  database-instrumentation:\n    continue-on-error: true\n"), encoding="utf-8")
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("suppresses failures" in error for error in errors))

    def test_rejects_missing_integration_trigger(self):
        path = self.root / ".github/workflows/codeql.yml"
        path.write_text(CORE_EVENT.replace(", codex/community-integration", ""), encoding="utf-8")
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("omits codex/community-integration" in error for error in errors))

    def test_main_target_allows_main_only_workflows_without_screenshot_job(self):
        (self.root / ".github/workflows/android.yml").write_text(ANDROID_MAIN, encoding="utf-8")
        (self.root / ".github/workflows/backend.yml").write_text(CORE_EVENT_MAIN, encoding="utf-8")
        (self.root / ".github/workflows/codeql.yml").write_text(CORE_EVENT_MAIN, encoding="utf-8")
        (self.root / ".github/workflows/r9-emulator-validation.yml").unlink()
        errors, info, _ = validate_repo(self.root, "main")
        self.assertEqual([], errors)
        self.assertEqual([], info)

    def test_rejects_missing_main_trigger_for_main_target(self):
        (self.root / ".github/workflows/codeql.yml").write_text(
            CORE_EVENT_MAIN.replace("branches: [main]", "branches: []"), encoding="utf-8"
        )
        errors, _, _ = validate_repo(self.root, "main")
        self.assertTrue(any("codeql.yml push trigger omits main" in error for error in errors))

    def test_rejects_unrecognized_target_branch(self):
        errors, _, _ = validate_repo(self.root, "feature/untrusted")
        self.assertTrue(any("unsupported protected target branch" in error for error in errors))

    def test_rejects_path_filtered_android_workflow(self):
        path = self.root / ".github/workflows/android.yml"
        text = ANDROID.replace(
            "  pull_request:\n    branches: [main, codex/community-integration]\n",
            "  pull_request:\n    branches: [main, codex/community-integration]\n    paths: [src/**]\n",
        )
        path.write_text(text, encoding="utf-8")
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("android.yml pull_request trigger is path-filtered" in error for error in errors))

    def test_backend_path_filter_is_reported_not_required(self):
        path = self.root / ".github/workflows/backend.yml"
        text = CORE_EVENT.replace(
            "  pull_request:\n    branches: [main, codex/community-integration]\n",
            "  pull_request:\n    branches: [main, codex/community-integration]\n    paths: [server/**]\n",
        )
        path.write_text(text, encoding="utf-8")
        errors, info, _ = validate_repo(self.root)
        self.assertEqual([], errors)
        self.assertTrue(any("path-filtered" in line for line in info))

    def test_rejects_unpinned_actions(self):
        path = self.root / ".github/workflows/codeql.yml"
        path.write_text(CORE_EVENT + "jobs:\n  check:\n    steps:\n      - uses: actions/checkout@v4\n", encoding="utf-8")
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("not pinned to a full commit SHA" in error for error in errors))

    def test_rejects_write_all_permissions(self):
        path = self.root / ".github/workflows/backend.yml"
        path.write_text(
            CORE_EVENT.replace("permissions:\n  contents: read", "permissions:\n  write-all"),
            encoding="utf-8",
        )
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("requests write-all permissions" in error for error in errors))

    def test_rejects_path_filtered_policy_workflow(self):
        path = self.root / ".github/workflows/r9-policy-integrity.yml"
        path.write_text(POLICY_WORKFLOW.replace("    branches: [main, codex/community-integration]\n  workflow_dispatch:", "    branches: [main, codex/community-integration]\n    paths: [src/**]\n  workflow_dispatch:"), encoding="utf-8")
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("path-filtered" in error for error in errors))

    def test_rejects_path_filtered_r9_emulator_workflow(self):
        path = self.root / ".github/workflows/r9-emulator-validation.yml"
        text = path.read_text(encoding="utf-8").replace(
            "    branches: [codex/community-integration]\n",
            "    branches: [codex/community-integration]\n    paths: [src/**]\n",
        )
        path.write_text(text, encoding="utf-8")
        errors, _, _ = validate_repo(self.root)
        self.assertTrue(any("R9 emulator workflow is path-filtered" in error for error in errors))


if __name__ == "__main__":
    unittest.main(verbosity=2)
