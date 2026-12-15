from pathlib import Path
import os
import subprocess
import tempfile
import unittest

GATE = Path(__file__).resolve().parents[1] / "check_change_sync.py"


class ChangeSyncTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.git("init", "-q", "-b", "main")
        self.put("README.md", "base\n")
        self.base = self.commit()

    def git(self, *args):
        return subprocess.check_output(
            ["git", "-c", "user.name=CI Fixture", "-c", "user.email=ci@example.invalid", *args],
            cwd=self.root, text=True,
        ).strip()

    def commit(self):
        self.git("add", "--all")
        self.git("commit", "-qm", "fixture")
        return self.git("rev-parse", "HEAD")

    def put(self, path, text):
        file = self.root / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(text, encoding="utf-8")

    def record(self, editions):
        self.put("docs/changes/fixture.md",
                 f"# Fixture\nEditions: {editions}\nChange: test\nVerification: smoke test pending\n")

    def run_gate(self):
        head = self.commit()
        return subprocess.run(["python3", str(GATE), self.base, head], cwd=self.root,
                              env={**os.environ, "PYTHONDONTWRITEBYTECODE": "1"},
                              capture_output=True, text=True)

    def test_docs_only(self):
        self.put("docs/note.md", "notes")
        self.assertEqual(self.run_gate().returncode, 0)

    def test_shared_requires_both(self):
        self.put("src/main/java/Fixture.java", "class Fixture{}")
        self.record("Main")
        r = self.run_gate()
        self.assertEqual(r.returncode, 1)
        self.assertIn("Guest", r.stderr)

    def test_shared_two_editions(self):
        self.put("build.gradle", "// build settings")
        self.record("Main, Guest")
        self.assertEqual(self.run_gate().returncode, 0)

    def test_guest_only(self):
        self.put("src/offlineGuest/AndroidManifest.xml", "<manifest/>")
        self.record("Guest")
        self.assertEqual(self.run_gate().returncode, 0)

    def test_server_change_needs_main_record(self):
        self.put("server/src/example.js", "// runtime")
        self.record("Guest")
        r = self.run_gate()
        self.assertEqual(r.returncode, 1)
        self.assertIn("Main", r.stderr)

    def test_unrelated_prior_record_does_not_count(self):
        self.record("Main")
        self.base = self.commit()
        self.put("server/migrations/fixture.sql", "-- migration")
        self.assertEqual(self.run_gate().returncode, 1)

    def test_test_only_pr_is_not_runtime_change(self):
        self.put("server/test/example.test.js", "// test only")
        self.assertEqual(self.run_gate().returncode, 0)
