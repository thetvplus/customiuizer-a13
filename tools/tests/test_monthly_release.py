import os
import subprocess
import tempfile
import unittest
from datetime import date
from functools import partial
from pathlib import Path
from unittest.mock import patch

from tools import monthly_notes as notes, monthly_release, release_history as history, signed_release as release


def gradle(name, code):
    return f'val lastVersion = {code}\nval lastVersionName = "{name}"\n'


def section(name, code, change):
    return f"## {name}\n\n`versionCode {code}`\n\n### UI\n\n- {change}\n\n"


class MonthlyNotesTest(unittest.TestCase):
    def test_includes_final_changes_deduplicates_and_preserves_both_languages(self):
        old = {file: f"# Changelog\n\n## {label}\n\n- Final {file}\n\n" +
               section("r2701.2", 151, "Faster startup.") + section("r2701.1", 150, "Faster startup") +
               section("r2612", 149, "Prior month") for file, (label, _) in notes.LOGS.items()}
        build, new = notes.prepare(gradle("r2701.2", 151), old, "r2701", "2027-01-31")
        self.assertEqual(gradle("r2701", 152), build)
        for file, text in new.items():
            self.assertEqual(1, text.count("Faster startup"))
            self.assertIn(f"- Final {file}", text)
            self.assertTrue(text.endswith(section("r2612", 149, "Prior month")))
            self.assertNotIn("r2701.", text)
            for broken in (text.replace("Prior month", "edited"), text.replace("### UI", "### UI\n- Faster startup")):
                with self.assertRaises(ValueError):
                    notes.check_notes("r2701.2", old, new | {file: broken})
        with self.assertRaisesRegex(ValueError, "missing or unordered"):
            notes.prepare(gradle("r2701.2", 151), {k: v.replace("r2701.1", "r2701.2") for k, v in old.items()},
                          "r2701", "2027-01-31")

    def test_notes_select_month_without_matching_dotted_versions(self):
        text = section("r2701.2", 151, "Intermediate") + section("r2701", 152, "Final")
        result = release.release_notes({"version_name": "r2701", "source_sha": "a" * 40,
                                        "run_id": 34, "run_attempt": 1}, text, text)
        self.assertEqual(2, result.count("- Final"))
        self.assertNotIn("Intermediate", result)


class MonthlyGitTest(unittest.TestCase):
    """Only temporary local repositories. No project refs or GitHub endpoints."""

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.remote = str(self.root / "remote.git")
        self.enterContext(patch.object(history, "ROOT", self.root))
        self.enterContext(patch.object(release, "ROOT", self.root))
        self.env = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
        self.env.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1")
        self.enterContext(patch.object(subprocess, "run", partial(subprocess.run, env=self.env)))
        history.git("init", "-q", "-b", "work")
        history.git("config", "user.name", "Test")
        history.git("config", "user.email", "test@example.invalid")
        history.git("config", "core.autocrlf", "false")
        history.git("init", "--bare", "-q", self.remote)
        history.git("remote", "add", "origin", self.remote)
        (self.root / "app").mkdir()
        self.logs = {file: "# Changelog\n\n" for file in notes.LOGS}

    def commit(self, name, code, *, title=None, tag=True):
        if history.MONTHLY.fullmatch(name) and not tag:
            _, self.logs = notes.prepare(gradle(*history.version("HEAD")), self.logs, name, "2027-01-31")
        else:
            for file, log in self.logs.items():
                self.logs[file] = log.replace("# Changelog\n\n", "# Changelog\n\n" + section(name, code, name))
        for file, text in {**self.logs, notes.GRADLE: gradle(name, code)}.items():
            (self.root / file).write_text(text, encoding="utf-8")
        history.git("add", "--", *self.logs, notes.GRADLE)
        history.git("commit", "-q", "-m", title or f"Release {name}")
        if tag:
            history.git("tag", name)
        return history.git("rev-parse", "HEAD").strip()

    def test_only_current_month_replaced_and_verified_rollback_restores_daily_chain(self):
        earlier = self.commit("r2611", 147)
        base = self.commit("r2612", 148)
        first = self.commit("r2701.1", 149, title="Release r2701.1 (#5)")
        with patch.object(history, "datetime") as clock:
            clock.now.return_value.date.return_value = date(2027, 1, 2)
            history.check_pr(base, "Release r2701.1")
            with self.assertRaisesRegex(ValueError, "draft PR"):
                history.check_pr(base, "feature")
        self.assertTrue(history.check_transition(first, "r2701.1", base))
        daily = self.commit("r2701.2", 150)
        stage = self.commit("r2701", 151, tag=False)
        history.check_pr(daily, "Release r2701")
        self.assertFalse(history.check_transition(stage, "r2701", daily))
        plan = history.plan(stage, write=True)
        self.assertEqual(base, plan.base)
        self.assertEqual(f"{plan.final}\n{base}\n{earlier}", history.git("rev-list", plan.final).strip())
        self.assertEqual("Release r2701", history.git("show", "-s", "--format=%s", plan.final).strip())
        self.assertEqual(history.git("rev-parse", stage + "^{tree}"), history.git("rev-parse", plan.final + "^{tree}"))
        history.git("push", "origin", f"{stage}:refs/heads/main")
        with self.assertRaises(ValueError):
            monthly_release.push(self.remote, daily, plan.final, plan.backup, stage, self.env)
        self.assertFalse(history.git("ls-remote", "origin", f"refs/heads/{plan.backup}"))
        with self.assertRaises(ValueError):
            history.finalized(plan.final, plan.name)
        self.dispatch(stage, "finalize", daily)
        history.git("fetch", "origin")
        self.assertEqual(plan, history.finalized(plan.final, plan.name))
        self.assertTrue(history.check_transition(plan.final, plan.name, daily))
        with self.assertRaisesRegex(ValueError, "release or tag exists"):
            self.dispatch(plan.final, "rollback", daily, tagged=True)
        self.assertEqual(plan.final, self.remote_head("main"))
        self.dispatch(plan.final, "rollback", daily)
        history.git("fetch", "origin")
        self.assertEqual(daily, history.git("rev-parse", "origin/main").strip())
        self.assertEqual(stage, history.git("rev-parse", "origin/" + plan.backup).strip())

    def remote_head(self, branch):
        result = history.git("ls-remote", "origin", f"refs/heads/{branch}")
        return result.split()[0] if result else None

    def dispatch(self, sha, operation, daily, *, tagged=False):
        def api(endpoint):
            if endpoint == "meta":
                return {"ssh_keys": ["ssh-ed25519 test"]}
            if endpoint.endswith("/latest"):
                return {"tag_name": "150-r2701.2", "target_commitish": daily}
            if "/git/ref/heads/" in endpoint:
                head = self.remote_head(endpoint.split("/git/ref/heads/")[1])
                return {"object": {"sha": head}} if head else None
            return {"object": {"sha": sha}} if tagged else None

        push = monthly_release.push

        def local_push(remote, before, after, backup, stage, env):
            self.assertIn("StrictHostKeyChecking=yes", env["GIT_SSH_COMMAND"])
            self.assertEqual("git@github.com:thetvplus/customiuizer-a13.git", remote)
            push(self.remote, before, after, backup, stage, self.env)

        with patch.object(release, "api", side_effect=api), patch.object(release, "optional_api", side_effect=api), \
                patch.object(release, "check_version_advance", return_value=daily), patch.object(release, "check_tag"), \
                patch.object(release, "main_ci"), patch.object(release, "environment_policy"), patch.object(release, "summary"), \
                patch.object(monthly_release, "push", side_effect=local_push):
            monthly_release.update(sha, f"{operation} r2701 from {sha}", "test-only")

    def test_first_month_only_accepts_pinned_legacy_root_and_tag(self):
        self.logs = {file: log + section("r2612.1", 145, "First") for file, log in self.logs.items()}
        root = self.commit("r2612.2", 146)
        stage = self.commit("r2612", 147, tag=False)
        with self.assertRaisesRegex(ValueError, "unrecognized root"):
            history.plan(stage)
        with patch.object(history, "LEGACY_ROOT", root):
            with self.assertRaisesRegex(ValueError, "tag"):
                history.plan(stage)
            with patch.object(history, "LEGACY_SOURCE", root):
                month = history.plan(stage, write=True)
                self.assertEqual("", history.parent(month.final, month.name))

    def test_detached_earlier_month_is_not_silently_skipped(self):
        self.commit("r2612", 148)
        self.commit("r2701.1", 149)
        stage = self.commit("r2701", 150, tag=False)
        detached = history.git("commit-tree", "HEAD^{tree}", "-m", "Release r2611").strip()
        history.git("tag", "r2611", detached)
        with self.assertRaisesRegex(ValueError, "Prior monthly tag r2611"):
            history.plan(stage)

    def test_unrelated_commit_or_regressing_code_cannot_be_squashed(self):
        self.commit("r2612", 148)
        self.commit("r2701.1", 149, title="unrelated")
        stage = self.commit("r2701", 150, tag=False)
        with self.assertRaisesRegex(ValueError, "linear Release"):
            history.plan(stage)
        with patch.object(history, "version", return_value=("r2701.1", 150)), self.assertRaisesRegex(ValueError, "versionCode"):
            history.plan(stage)

    def test_wrong_operation_or_sha_stops_before_network_or_mutation(self):
        sha = self.commit("r2701", 150)
        with patch.object(release, "api") as api, patch.object(monthly_release, "push") as push:
            for invalid in ("", f"finalize r2612 from {sha}", "rollback r2701 from main"):
                with self.assertRaisesRegex(ValueError, "Confirm"):
                    monthly_release.update(sha, invalid, "test")
            api.assert_not_called()
            push.assert_not_called()
