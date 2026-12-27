import tempfile
import unittest
from pathlib import Path

from tools import ci_contract_scan
from tools.release_workflow_contract import FILES, parse_workflow, protected_workflow_errors

ROOT = Path(__file__).resolve().parents[2]


class ReleaseWorkflowContractTest(unittest.TestCase):
    def test_real_protected_workflows_have_strict_structure(self):
        for name in FILES:
            path = ROOT / ".github/workflows" / name
            self.assertEqual([], protected_workflow_errors(path, path.read_text(encoding="utf-8")))

    def check_mutation(self, name, before, after):
        path = ROOT / ".github/workflows" / name
        text = path.read_text(encoding="utf-8")
        self.assertIn(before, text)
        errors = protected_workflow_errors(path, text.replace(before, after, 1))
        self.assertTrue(errors, f"Mutation escaped release contract: {before!r}")

    def test_signing_exemption_requires_real_environment_ref_and_cleanup(self):
        for before, after in (("environment: release-signing", "environment: unprotected"),
                              ("refs/heads/main", "refs/heads/feature"),
                              ("needs: validate", "needs: other"),
                              ("workflow_dispatch:", "pull_request:"),
                              ("if: always()", "if: success()"),
                              ("contents: read", "contents: write"),
                              ("/candidate/SHA256SUMS", "/a13-signing/keystore.properties"),
                              ("python tools/signed_release.py build", "echo $A13_STORE_PASSWORD"),
                              ("A13_KEY_PASSWORD }}", "A14_KEY_PASSWORD }}")):
            with self.subTest(before=before):
                self.check_mutation("a13-signed-build.yml", before, after)

    def test_publishing_default_authorization_receipt_and_environment_cannot_be_weakened(self):
        for before, after in (("default: actions-only", "default: both"),
                              ("environment: release-publishing", "environment: release-signing"),
                              (" && inputs.authorization != ''", ""),
                              ("VERIFIED_ARTIFACT_ID", "IGNORED_ARTIFACT_ID"),
                              ("A13_XPOSED_RELEASE_TOKEN }}", "OTHER_TOKEN }}")):
            with self.subTest(before=before):
                self.check_mutation("a13-promote-release.yml", before, after)

    def test_history_is_manual_main_only_and_serialized_with_publication(self):
        for before, after in (("workflow_dispatch:", "push:"), ("refs/heads/main", "refs/heads/testing"),
                              ("release-history", "release-publishing"), ("fetch-depth: 0", "fetch-depth: 1"),
                              ("group: a13-release-publish", "group: history"), ("required: true", "required: false"),
                              ("python tools/monthly_release.py", "git push"), ("contents: read", "contents: write")):
            with self.subTest(before=before):
                self.check_mutation("a13-monthly.yml", before, after)

    def test_workflow_name_alone_never_exempts_unsafe_ci(self):
        with tempfile.TemporaryDirectory() as td:
            for name in ("ordinary-ci.yml", "a13-signed-build.yml"):
                path = Path(td) / name
                path.write_text("name: unsafe\non:\n  pull_request:\njobs:\n  build:\n    steps:\n      - run: ./gradlew -PofficialRelease=true assembleRelease\n        env:\n          KEY: ${{ secrets.A13_KEYSTORE_BASE64 }}\n", encoding="utf-8")
                self.assertIn("CI_SIGNING", "\n".join(ci_contract_scan.scan_workflow(path, "main", "main")))

    def test_duplicate_yaml_and_aliased_secret_scope_are_rejected(self):
        for text in ("jobs: {}\njobs: {}", "env: &shared {KEY: secret}\njobs: *shared"):
            with self.assertRaises(ValueError):
                parse_workflow(text)

    def test_auto_release_chains_are_guarded(self):
        signed = parse_workflow((ROOT / ".github/workflows/a13-signed-build.yml").read_text(encoding="utf-8"))
        stable = parse_workflow((ROOT / ".github/workflows/a13-promote-release.yml").read_text(encoding="utf-8"))
        self.assertEqual(["A13 CI"], signed["on"]["workflow_run"]["workflows"])
        self.assertEqual(["A13 Signed Build"], stable["on"]["workflow_run"]["workflows"])
        self.assertIn("needs.validate.outputs.ready == 'true'", signed["jobs"]["sign"]["if"])
        self.assertIn("github.event.workflow_run.head_sha == github.sha", stable["jobs"]["publish"]["if"])

    def test_ci_inspects_develop_without_signing_on_the_same_job_as_the_required_checks(self):
        data = parse_workflow((ROOT / ".github/workflows/a13-ci.yml").read_text(encoding="utf-8"))
        self.assertNotIn("secrets.", str(data))
        self.assertEqual({"fast"}, set(data["jobs"]))
        job = data["jobs"]["fast"]
        self.assertNotIn("environment", job)
        self.assertEqual("github.event.deleted != true", job["if"])
        self.assertEqual(["main"], data["on"]["pull_request"]["branches"])
        self.assertIn("ready_for_review", data["on"]["pull_request"]["types"])
        self.assertNotIn("paths-ignore", data["on"]["push"])
        self.assertEqual(["r[0-9][0-9][0-9][0-9]", "r[0-9][0-9][0-9][0-9].*"], data["on"]["push"]["tags"])
        steps = {step["name"]: step for step in job["steps"]}
        self.assertEqual("python tools/signed_release.py check-pr", steps["Release PR history"]["run"])
        self.assertEqual("github.event_name == 'pull_request'", steps["Release PR history"]["if"])
        self.assertIn(":app:assembleDevelop", steps["Develop build and fatal lint"]["run"])
        self.assertIn(":app:lintVitalDevelop", steps["Develop build and fatal lint"]["run"])
        self.assertIn("mapping/develop/usage.txt", steps["Upload CI artifacts"]["with"]["path"])
        self.assertIn("check_release_build_graph.py", steps["Release graph without signing or APK assembly"]["run"])


if __name__ == "__main__":
    unittest.main()
