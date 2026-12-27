#!/usr/bin/env python3
"""Protected A13 signing and promotion. Ordinary CI never invokes signing.

Successful A13 CI on the exact main commit triggers signing.
A separate promotion verifies and publishes the original attested candidate.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import quote

try:
    from .check_release_metadata import MONTHLY, VERSION, monthly_release, next_release, source_version, version_order
    from . import release_history
    from .verify_apk_provenance import verify_apk_provenance
except ImportError:
    from check_release_metadata import MONTHLY, VERSION, monthly_release, next_release, source_version, version_order
    import release_history
    from verify_apk_provenance import verify_apk_provenance

ROOT = Path(__file__).resolve().parent.parent
POLICY = json.loads((ROOT / "tools/release-policy.json").read_text(encoding="utf-8"))
REPO = POLICY["repository"]
DOWNLOAD = POLICY["download_repository"]
CERT = POLICY["certificate_sha256"]
WORKFLOW = ".github/workflows/a13-signed-build.yml"
SHA = re.compile(r"[0-9a-f]{40}")
SECRETS = ("A13_KEYSTORE_BASE64", "A13_STORE_PASSWORD", "A13_KEY_ALIAS", "A13_KEY_PASSWORD")
CANDIDATE_FILES = {"build-metadata.json", "SHA256SUMS", "release-notes.md", "attestation.sigstore.json"}
RELEASE_FILES = {"build-metadata.json"}


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValueError(message)


def command(*args: str, env: dict | None = None, data: bytes | None = None) -> bytes:
    result = subprocess.run(list(args), cwd=ROOT, env=env, input=data, capture_output=True)
    # Never include arguments, environment, or child output in an exception:
    # keytool and Gradle diagnostics can contain signing values.
    require(result.returncode == 0, f"{Path(args[0]).name} failed; operation stopped")
    return result.stdout


def api(endpoint: str, *, env: dict | None = None, method: str = "GET", body=None):
    args = ["gh", "api", endpoint, "--method", method]
    if body is not None:
        args += ["--input", "-"]
    return json.loads(command(*args, env=env, data=None if body is None else json.dumps(body).encode()))


def optional_api(endpoint: str, *, env: dict | None = None):
    result = subprocess.run(["gh", "api", endpoint], cwd=ROOT, env=env, capture_output=True)
    if result.returncode == 0:
        return json.loads(result.stdout)
    require(b"(HTTP 404)" in result.stderr, "GitHub request failed; absence was not established")
    return None


def digest(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def write_json(path: Path, value) -> None:
    path.write_text(json.dumps(value, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def output(**values) -> None:
    if os.environ.get("GITHUB_OUTPUT"):
        with Path(os.environ["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as stream:
            for key, value in values.items():
                stream.write(f"{key}={value}\n")


def summary(message: str) -> None:
    print(message)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with Path(os.environ["GITHUB_STEP_SUMMARY"]).open("a", encoding="utf-8") as stream:
            stream.write(message + "\n\n")


def native_source(env: dict = os.environ) -> str:
    require(env.get("GITHUB_REPOSITORY") == REPO
            and env.get("GITHUB_REPOSITORY_ID") == str(POLICY["repository_id"])
            and env.get("GITHUB_EVENT_NAME") in {"workflow_dispatch", "workflow_run"}
            and env.get("GITHUB_REF") == "refs/heads/main", "Only native main release workflows are trusted")
    sha = env.get("GITHUB_SHA", "")
    require(SHA.fullmatch(sha) is not None, "A full native source SHA is required")
    if env["GITHUB_EVENT_NAME"] == "workflow_run":
        path = env.get("GITHUB_EVENT_PATH")
        require(bool(path), "Missing GitHub workflow event")
        event = json.loads(Path(path).read_text(encoding="utf-8"))
        incoming = event.get("workflow_run", {})
        expected = {"A13 Signed Build": ("a13-ci.yml", "push"),
                    "A13 Stable Release": ("a13-signed-build.yml", "workflow_run")}
        require(env.get("GITHUB_WORKFLOW") in expected, "Untrusted auto-release workflow")
        workflow_file, origin = expected[env["GITHUB_WORKFLOW"]]
        workflow_path = f".github/workflows/{workflow_file}"
        require(incoming.get("path") == workflow_path and incoming.get("event") == origin
                and incoming.get("head_sha") == sha and incoming.get("head_branch") == "main"
                and incoming.get("head_repository", {}).get("full_name") == REPO
                and incoming.get("head_repository", {}).get("id") == POLICY["repository_id"]
                and incoming.get("conclusion") == "success" and incoming.get("status") == "completed",
                "Auto-release trigger is not a successful native exact-main workflow")
        run_id = incoming.get("id")
        require(isinstance(run_id, int) and run_id > 0, "Auto-release trigger has no native run ID")
        workflow = api(f"repos/{REPO}/actions/workflows/{workflow_file}")
        require(workflow.get("path") == workflow_path and workflow.get("state") == "active"
                and incoming.get("workflow_id") == workflow["id"],
                "Auto-release trigger workflow is not active or authentic")
        fresh = api(f"repos/{REPO}/actions/runs/{run_id}")
        check_run(fresh, workflow, sha, {origin})
        require(incoming.get("run_attempt") == fresh["run_attempt"],
                "Auto-release trigger attempt changed")
    require(command("git", "rev-parse", "HEAD").decode().strip() == sha, "Checkout differs from native source SHA")
    require(not command("git", "status", "--porcelain", "--untracked-files=no").strip(), "Tracked checkout is dirty")
    return sha


def current_main(sha: str) -> None:
    require(api(f"repos/{REPO}/git/ref/heads/main")["object"]["sha"] == sha,
            "main moved; run complete CI and confirm its new exact SHA")


def check_environment(record: dict, branches: dict, *, history: bool = False) -> None:
    reviewed = any(rule.get("type") == "required_reviewers" and rule.get("reviewers")
                   for rule in record.get("protection_rules", []))
    require(reviewed == history, "Only release-history requires reviewers")
    require(record.get("can_admins_bypass") is False, "Environment must disable admin bypass")
    require(record.get("deployment_branch_policy") == {"protected_branches": False, "custom_branch_policies": True},
            "Environment requires an explicit main-only branch policy")
    rules = branches.get("branch_policies", [])
    require(branches.get("total_count") == 1 and len(rules) == 1
            and rules[0].get("name") == "main" and rules[0].get("type") == "branch",
            "Environment must allow only the main branch, with no tag/wildcard rules")


def environment_policy(name: str) -> None:
    check_environment(api(f"repos/{REPO}/environments/{name}"),
                      api(f"repos/{REPO}/environments/{name}/deployment-branch-policies?per_page=100"),
                      history=name == "release-history")


def check_run(record: dict, workflow: dict, sha: str, events: set[str]) -> None:
    require(record.get("workflow_id") == workflow["id"] and record.get("path") == workflow["path"]
            and record.get("head_sha") == sha and record.get("head_branch") == "main"
            and record.get("head_repository", {}).get("full_name") == REPO
            and record.get("head_repository", {}).get("id") == POLICY["repository_id"]
            and record.get("event") in events and record.get("status") == "completed"
            and record.get("conclusion") == "success", "Run is not successful native exact-main CI/build")


def successful_jobs(record: dict, expected: dict[str, set[str]], *, allow_unsigned: bool = False) -> bool:
    jobs = api(f"repos/{REPO}/actions/runs/{record['id']}/attempts/{record['run_attempt']}/jobs?per_page=100")
    require(jobs.get("total_count") == len(expected) and len(jobs["jobs"]) == len(expected), "Unexpected or missing jobs")
    require({job["name"] for job in jobs["jobs"]} == set(expected), "Wrong CI/build jobs")
    signed = True
    for job in jobs["jobs"]:
        if allow_unsigned and job["name"] == "sign" and job.get("status") == "completed" and job.get("conclusion") == "skipped":
            signed = False
            continue
        require(job.get("status") == "completed" and job.get("conclusion") == "success", "A required job was skipped or failed")
        passed = {step["name"] for step in job.get("steps", []) if step.get("conclusion") == "success"}
        require(expected[job["name"]] <= passed, "A required verification/build step was skipped or failed")
    return signed


def main_ci(sha: str) -> dict:
    filename = "a13-ci.yml"
    workflow = api(f"repos/{REPO}/actions/workflows/{filename}")
    require(workflow["path"] == f".github/workflows/{filename}" and workflow.get("state") == "active", "Wrong CI workflow")
    expected = {"fast": {"Full verifier", "Python tool tests", "Static governance checks", "CI portability",
                         "Release graph without signing or APK assembly", "Develop build and fatal lint",
                         "Require optimized inspection files", "Upload CI artifacts"}}
    records = api(f"repos/{REPO}/actions/workflows/{filename}/runs?head_sha={sha}&branch=main&per_page=100")
    for record in records["workflow_runs"]:
        try:
            fresh = api(f"repos/{REPO}/actions/runs/{record['id']}")
            check_run(fresh, workflow, sha, {"push", "workflow_dispatch"})
            successful_jobs(fresh, expected)
        except ValueError:
            continue
        return {filename: {"run_id": fresh["id"], "run_attempt": fresh["run_attempt"]}}
    raise ValueError(f"No fully successful {filename} on the exact main SHA")


def check_version_advance(name: str, code: int) -> str:
    latest = api(f"repos/{REPO}/releases/latest")
    sha = latest["target_commitish"]
    require(SHA.fullmatch(sha) is not None, "Latest source must use an exact SHA")
    previous, previous_code = source_version(source_file("app/build.gradle.kts", sha))
    require(latest["tag_name"] == previous, "Latest stable tag differs from its source")
    require(code > previous_code, "versionCode must increase from the latest release")
    expected = monthly_release(previous) if MONTHLY.fullmatch(name) else next_release(previous, datetime.now(timezone.utc).date())
    require(name == expected, f"Expected {expected} after {previous}")
    return sha


def check_pr(pr: dict) -> None:
    if pr["draft"]:
        return
    previous, code, source = release_history.check_pr(pr["base"]["sha"], pr["title"])
    latest = api(f"repos/{REPO}/releases/latest")
    require(latest["tag_name"] == previous and latest["target_commitish"] == source,
            "Wait for the base commit to be published before merging another release")
    if MONTHLY.fullmatch(previous):
        for repo, tag in ((REPO, previous), (DOWNLOAD, f"{code}-{previous}")):
            records = api(f"repos/{repo}/releases?per_page=2")
            require(len(records) == 1 and records[0]["tag_name"] == tag and records[0]["target_commitish"] == source
                    and not records[0]["draft"] and not records[0]["prerelease"],
                    "Complete monthly publication and retention in both repositories first")
            check_tag(repo, tag, source, dict(os.environ), must_exist=True)


def preflight() -> str | None:
    sha = native_source()
    automatic = os.environ["GITHUB_EVENT_NAME"] == "workflow_run"
    if not automatic:
        event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))
        require(event.get("inputs", {}).get("source_sha") == sha, "Confirmed source SHA differs from native main SHA")
    current_main(sha)
    environment_policy("release-signing")
    main_ci(sha)
    name, code = source_version((ROOT / "app/build.gradle.kts").read_text(encoding="utf-8"))
    require(code > POLICY["baseline_version_code"] and name != POLICY["baseline_version"], "Bump version before signing a new candidate")
    existing = find_release(REPO, name, {"version_name": name, "version_code": code}, dict(os.environ))
    tagged = optional_api(f"repos/{REPO}/git/ref/tags/{name}")
    if existing is not None or tagged is not None:
        require(existing is not None and tagged is not None and existing.get("draft") is False,
                "Incomplete release/tag; recover its original signed candidate instead of rebuilding")
        published_sha = existing.get("target_commitish", "")
        require(existing.get("prerelease") is False and SHA.fullmatch(published_sha) is not None,
                "Existing release is not a stable release with a full source SHA")
        check_tag(REPO, name, published_sha, dict(os.environ), must_exist=True)
        require(release_history.published(sha, name) == published_sha, "An existing version cannot cover another main commit")
        output(ready="false")
        summary(f"Already released: {name} ({code}), source `{published_sha}`. Use the original candidate to recover Xposed publication if needed.")
        return None
    run_id = previous_candidate(sha)
    if run_id is not None:
        output(ready="false")
        summary(f"A signed candidate already exists for `{sha}`. Use original build {run_id} to recover publication.")
        return None
    if not release_history.check_transition(sha, name, check_version_advance(name, code)):
        output(ready="false")
        summary(f"Prepared {name} at `{sha}`. Awaiting manual A13 Monthly Release. No signing.")
        return None
    current_main(sha)
    output(source_sha=sha, ready="true")
    summary(f"Signing request: {name} ({code}), exact main `{sha}`. Native Fast/Full CI, certificate and main-only Environment policy will be enforced.")
    return sha


def previous_candidate(sha: str) -> int | None:
    endpoint = f"repos/{REPO}/actions/workflows/a13-signed-build.yml/runs?head_sha={sha}&branch=main&status=success&per_page=100"
    records = api(endpoint)
    require(records["total_count"] <= 100, "Too many signed build runs to establish candidate absence")
    for record in records["workflow_runs"]:
        jobs = api(f"repos/{REPO}/actions/runs/{record['id']}/attempts/{record['run_attempt']}/jobs")
        if any(job["name"] == "sign" and job.get("conclusion") == "success" for job in jobs["jobs"]):
            return record["id"]
    if int(os.environ.get("GITHUB_RUN_ATTEMPT", "1")) > 1:
        run_id = int(os.environ["GITHUB_RUN_ID"])
        records = api(f"repos/{REPO}/actions/runs/{run_id}/artifacts?per_page=100")
        require(records["total_count"] <= 100, "Too many artifacts to establish candidate absence")
        if any(re.fullmatch(rf"a13-signed-{run_id}-[1-9][0-9]*", item["name"]) for item in records["artifacts"]):
            return run_id
    return None


def property_escape(value: str) -> str:
    escaped = []
    # Properties.load(InputStream) is ISO-8859-1; emit UTF-16 Unicode escapes.
    encoded = value.encode("utf-16-be")
    for unit in (int.from_bytes(encoded[i:i + 2], "big") for i in range(0, len(encoded), 2)):
        char = chr(unit)
        if char in "\\ :=#!":
            escaped.append("\\" + char)
        elif char in "\t\n\r\f":
            escaped.append({"\t": "\\t", "\n": "\\n", "\r": "\\r", "\f": "\\f"}[char])
        elif unit < 32 or unit > 126:
            escaped.append(f"\\u{unit:04x}")
        else:
            escaped.append(char)
    return "".join(escaped)


def signing_directory() -> Path:
    temp = Path(os.environ["RUNNER_TEMP"]).resolve(strict=True)
    folder = temp / "a13-signing"
    require(not folder.is_symlink() and folder.resolve().parent == temp, "Invalid temporary signing directory")
    return folder


def cleanup() -> None:
    folder = signing_directory()
    if folder.exists():
        shutil.rmtree(folder)


def prepare_signing(env: dict = os.environ) -> Path:
    require(all(env.get(key) for key in SECRETS), "Missing A13 signing Environment secret; no replacement key is permitted")
    folder = signing_directory()
    folder.mkdir(mode=0o700, exist_ok=False)
    store = folder / "release.p12"
    try:
        encoded = "".join(env["A13_KEYSTORE_BASE64"].split())
        decoded = base64.b64decode(encoded, validate=True)
        # PKCS#12 is ASN.1 DER. Reject JKS (and empty/other formats) before
        # keytool's compatibility auto-detection can accept a different store.
        require(decoded[:1] == b"\x30", "Signing secret must contain a PKCS#12 store")
        store.write_bytes(decoded)
        store.chmod(0o600)
        certificate = command("keytool", "-exportcert", "-storetype", "PKCS12", "-keystore", str(store),
                              "-storepass:env", "A13_STORE_PASSWORD", "-alias", env["A13_KEY_ALIAS"], env=env)
        require(hashlib.sha256(certificate).hexdigest() == CERT, "A13 signing certificate mismatch; refusing to build")
        properties = {"storeFile": str(store), "storePassword": env["A13_STORE_PASSWORD"],
                      "keyAlias": env["A13_KEY_ALIAS"], "keyPassword": env["A13_KEY_PASSWORD"]}
        config = folder / "keystore.properties"
        config.write_text("".join(f"{key}={property_escape(value)}\n" for key, value in properties.items()), encoding="ascii")
        config.chmod(0o600)
        return config
    except Exception:
        cleanup()
        raise


def build() -> None:
    # Revalidate immediately before touching any signing secret.
    sha = preflight()
    require(sha is not None, "Signing is no longer needed; recover publication from the original candidate")
    try:
        # Bootstrap the cold toolchain before any signing file exists. Its output
        # is safe to show and diagnoses download/configuration failures directly.
        private_env = set(SECRETS) | {"GH_TOKEN", "GITHUB_TOKEN", "CUSTOMIUIZER_A13_KEYSTORE_PROPERTIES"}
        build_env = {key: value for key, value in os.environ.items() if key not in private_env}
        with tempfile.TemporaryDirectory(prefix="a13-build-", dir=os.environ["RUNNER_TEMP"]) as temporary:
            build_env["GRADLE_USER_HOME"] = str(Path(temporary) / "gradle-home")
            gradlew = str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
            args = (gradlew, "--no-daemon", "--no-configuration-cache", "--no-build-cache", "--no-scan",
                    "--project-cache-dir", str(Path(temporary) / "project-cache"))
            bootstrap = subprocess.run([*args, "-PofficialRelease=false", ":app:help"], cwd=ROOT, env=dict(build_env))
            require(bootstrap.returncode == 0, "Unsigned Gradle bootstrap failed; signing was not started")
            require(preflight() == sha, "Signing is no longer needed after Gradle bootstrap")
            config = prepare_signing()
            build_env["CUSTOMIUIZER_A13_KEYSTORE_PROPERTIES"] = str(config)
            # Official output stays private, and all inputs/caches are temporary.
            command(*args, ":app:assembleRelease", ":app:lintVitalRelease", "-PofficialRelease=true",
                    f"-PreleaseSourceSha={sha}", env=build_env)
    finally:
        cleanup()


def sdk_tool(name: str) -> str:
    base = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    require(bool(base), "Android SDK is required for APK verification")
    suffix = ".bat" if os.name == "nt" and name == "apksigner" else ".exe" if os.name == "nt" else ""
    tool = Path(base) / "build-tools/37.0.0" / (name + suffix)
    require(tool.is_file(), f"Missing pinned Android tool: {name}")
    return str(tool)


def check_signature(text: str) -> None:
    lines = text.splitlines()
    require("Verified using v2 scheme (APK Signature Scheme v2): true" in lines, "APK v2 signature verification failed")
    counts = [line for line in lines if line.startswith("Number of signers:")]
    require(counts == ["Number of signers: 1"], "APK must have exactly one signer")
    # Build Tools 37 identifies the signer by scheme instead of numbering it.
    certificates = [line for line in lines if "certificate SHA-256 digest:" in line]
    require(len(certificates) == 1 and certificates[0] in (
        f"V2 Signer: certificate SHA-256 digest: {CERT}",
        f"Signer #1 certificate SHA-256 digest: {CERT}",
    ), "APK must have exactly the historical A13 certificate")


def check_badging(text: str, name: str, code: int) -> None:
    match = re.search(r"package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", text)
    require(match is not None and match.groups() == ("tv.withaibuild.customiuizer.r13", str(code), name), "APK package/version mismatch")
    # Older A13 builds shipped without native libraries. Compose adds arm64-v8a.
    native = [line for line in text.splitlines() if line.startswith("native-code:")]
    require(re.search(r"(?:sdkVersion|minSdkVersion):'33'", text) is not None and "targetSdkVersion:'34'" in text
            and native in ([], ["native-code: 'arm64-v8a'"])
            and "application-debuggable" not in text and "application-testOnly" not in text,
            "APK SDK, ABI or release flags differ")


def verify_apk(apk: Path, sha: str, name: str, code: int) -> dict:
    check_signature(command(sdk_tool("apksigner"), "verify", "--verbose", "--print-certs", str(apk)).decode())
    command(sdk_tool("zipalign"), "-c", "-P", "16", "4", str(apk))
    check_badging(command(sdk_tool("aapt2"), "dump", "badging", str(apk)).decode(), name, code)
    verify_apk_provenance(apk, sha, name, code)
    with zipfile.ZipFile(apk) as archive:
        native = {name.split("/")[1] for name in archive.namelist() if name.startswith("lib/") and name.endswith(".so")}
        require(native <= {"arm64-v8a"}, "APK contains an unsupported native ABI")
        require(archive.read("META-INF/xposed/java_init.list").decode().strip() == "tv.withaibuild.customiuizer.MainModule", "APK Xposed entry differs")
        props = archive.read("META-INF/xposed/module.prop").decode()
        require("minApiVersion=102" in props and "targetApiVersion=102" in props, "APK Xposed API differs")
    return {"apk": apk.name, "apk_sha256": digest(apk), "apk_size": apk.stat().st_size,
            "certificate_sha256": CERT, "version_name": name, "version_code": code}


def changelog_section(text: str, version: str) -> str:
    match = re.search(rf"(?ms)^## {re.escape(version)}(?:\s|$).*?(?=^## |\Z)", text)
    require(match is not None, f"Missing changelog section for {version}")
    return match[0].strip()


def release_notes(metadata: dict, chinese: str, english: str) -> str:
    return (f"## 简体中文\n\n{changelog_section(chinese, metadata['version_name'])}\n\n"
            f"## English\n\n{changelog_section(english, metadata['version_name'])}\n\n"
            f"## Build / 构建\n\n[Source / 源码](https://github.com/{REPO}/commit/{metadata['source_sha']}) · "
            f"[Signed build](https://github.com/{REPO}/actions/runs/{metadata['run_id']}/attempts/{metadata['run_attempt']})\n\n"
            "APK checksums and attestation are retained in the original build artifact.\n"
            "APK 校验和及来源证明保留于原始构建产物。\n")


def candidate(folder: Path) -> None:
    sha = native_source()
    current_main(sha)
    apks = list((ROOT / "app/build/outputs/apk/release").glob("*.apk"))
    require(len(apks) == 1, "Expected exactly one Release APK")
    for name in ("mapping.txt", "configuration.txt", "usage.txt"):
        require((ROOT / "app/build/outputs/mapping/release" / name).is_file(), "Missing R8 output")
    version, code = source_version((ROOT / "app/build.gradle.kts").read_text(encoding="utf-8"))
    folder.mkdir(exist_ok=False)
    apk = folder / f"CustoMIUIzer-A13-{version}.apk"
    shutil.copyfile(apks[0], apk)
    metadata = verify_apk(apk, sha, version, code)
    metadata.update(schema=2, repository=REPO, repository_id=POLICY["repository_id"], source_sha=sha,
                    source_ref="refs/heads/main", workflow=WORKFLOW, run_id=int(os.environ["GITHUB_RUN_ID"]),
                    run_attempt=int(os.environ["GITHUB_RUN_ATTEMPT"]), ci=main_ci(sha))
    notes = folder / "release-notes.md"
    notes.write_text(release_notes(metadata, *( (ROOT / f).read_text(encoding="utf-8")
                                             for f in ("CHANGELOG.md", "CHANGELOG_EN.md"))), encoding="utf-8")
    metadata["notes_sha256"] = digest(notes)
    write_json(folder / "build-metadata.json", metadata)
    (folder / "SHA256SUMS").write_text(checksums(folder, metadata), encoding="ascii")
    summary(f"Verified {version} ({code}); source `{sha}`; APK SHA-256 `{metadata['apk_sha256']}`. Candidate only; no Release created.")


def checksums(folder: Path, metadata: dict) -> str:
    return "".join(f"{digest(folder / name)}  {name}\n" for name in (metadata["apk"], "build-metadata.json", "release-notes.md"))


def check_attestation(results: list, metadata: dict) -> None:
    invocation = f"https://github.com/{REPO}/actions/runs/{metadata['run_id']}/attempts/{metadata['run_attempt']}"
    for result in results:
        verified = result.get("verificationResult", {})
        statement = verified.get("statement", {})
        predicate = statement.get("predicate", {})
        definition = predicate.get("buildDefinition", {})
        if (str(verified.get("signature", {}).get("certificate", {}).get("sourceRepositoryIdentifier")) == str(POLICY["repository_id"])
                and statement.get("predicateType") == "https://slsa.dev/provenance/v1"
                and predicate.get("runDetails", {}).get("metadata", {}).get("invocationId") == invocation
                and definition.get("externalParameters", {}).get("workflow") ==
                {"repository": f"https://github.com/{REPO}", "path": WORKFLOW, "ref": "refs/heads/main"}
                and any(item.get("digest", {}).get("gitCommit") == metadata["source_sha"]
                        for item in definition.get("resolvedDependencies", []))):
            return
    raise ValueError("Verified attestation has another repository/workflow/source/run/attempt")


def attest(folder: Path, metadata: dict) -> None:
    for name in (metadata["apk"], "build-metadata.json"):
        verified = json.loads(command("gh", "attestation", "verify", str(folder / name), "--repo", REPO,
            "--bundle", str(folder / "attestation.sigstore.json"), "--signer-workflow", f"{REPO}/{WORKFLOW}",
            "--signer-digest", metadata["source_sha"], "--source-digest", metadata["source_sha"],
            "--source-ref", "refs/heads/main", "--deny-self-hosted-runners", "--format", "json"))
        check_attestation(verified, metadata)


def source_file(path: str, sha: str) -> str:
    record = api(f"repos/{REPO}/contents/{path}?ref={sha}")
    return base64.b64decode(record["content"]).decode("utf-8")


def check_metadata(metadata: dict, record: dict) -> None:
    expected = {"schema": 2, "repository": REPO, "repository_id": POLICY["repository_id"], "source_sha": record["head_sha"],
                "source_ref": "refs/heads/main", "workflow": WORKFLOW, "run_id": record["id"],
                "run_attempt": record["run_attempt"], "certificate_sha256": CERT}
    require(all(metadata.get(key) == value for key, value in expected.items()), "Candidate metadata differs from selected build")
    require(VERSION.fullmatch(metadata.get("version_name", "")) is not None, "Invalid A13 version")
    require(metadata.get("apk") == f"CustoMIUIzer-A13-{metadata['version_name']}.apk", "Wrong candidate APK name")


def extract_candidate(data: bytes, folder: Path) -> None:
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        entries = archive.infolist()
        names = [entry.filename for entry in entries]
        apk_names = [name for name in names if re.fullmatch(rf"CustoMIUIzer-A13-{VERSION.pattern}\.apk", name)]
        require(len(apk_names) == 1 and len(names) == 5 and set(names) == CANDIDATE_FILES | set(apk_names), "Unexpected candidate files")
        require(sum(entry.file_size for entry in entries) < 64 * 1024 * 1024
                and all((entry.external_attr >> 16) & 0o170000 != 0o120000 for entry in entries), "Unsafe candidate archive")
        folder.mkdir(exist_ok=False)
        for entry in entries:
            (folder / entry.filename).write_bytes(archive.read(entry))


def fetch_candidate(run_id: str, folder: Path, *, allow_unsigned: bool = False) -> dict | None:
    require(run_id.isdecimal() and int(run_id) > 0, "Build run ID must be a positive integer")
    native_source()
    workflow = api(f"repos/{REPO}/actions/workflows/a13-signed-build.yml")
    record = api(f"repos/{REPO}/actions/runs/{run_id}")
    require(workflow["path"] == WORKFLOW and SHA.fullmatch(record.get("head_sha", "")) is not None, "Wrong build workflow/source")
    check_run(record, workflow, record["head_sha"], {"workflow_dispatch", "workflow_run"})
    signed = successful_jobs(record, {"validate": {"Check exact main and CI"}, "sign": {
        "Build official APK once", "Verify signed APK", "Attest APK and metadata", "Verify attestation", "Upload signed candidate"}},
        allow_unsigned=allow_unsigned)
    if not signed:
        summary(f"Build {run_id} skipped signing after successful validation; no new candidate to promote.")
        return None
    artifacts = api(f"repos/{REPO}/actions/runs/{run_id}/artifacts?per_page=100")
    require(artifacts.get("total_count", 0) <= 100, "Ambiguous artifact listing")
    matches = [item for item in artifacts["artifacts"]
               if item["name"] == f"a13-signed-{run_id}-{record['run_attempt']}" and not item["expired"]]
    require(len(matches) == 1, "Original signed artifact missing/expired; do not rebuild for recovery")
    artifact = matches[0]
    archive = command("gh", "api", f"repos/{REPO}/actions/artifacts/{artifact['id']}/zip")
    require(artifact.get("digest") == "sha256:" + hashlib.sha256(archive).hexdigest(), "Artifact archive digest mismatch")
    extract_candidate(archive, folder)
    metadata = json.loads((folder / "build-metadata.json").read_text(encoding="utf-8"))
    check_metadata(metadata, record)
    attest(folder, metadata)
    version, code = source_version(source_file("app/build.gradle.kts", metadata["source_sha"]))
    require((metadata["version_name"], metadata["version_code"]) == (version, code), "Candidate version differs from source")
    require(verify_apk(folder / metadata["apk"], metadata["source_sha"], version, code) ==
            {key: metadata[key] for key in ("apk", "apk_sha256", "apk_size", "certificate_sha256", "version_name", "version_code")}, "APK damaged or replaced")
    require((folder / "SHA256SUMS").read_text(encoding="ascii") == checksums(folder, metadata)
            and digest(folder / "release-notes.md") == metadata["notes_sha256"], "Candidate checksum/notes mismatch")
    expected_notes = release_notes(metadata, *(source_file(f, metadata["source_sha"]) for f in ("CHANGELOG.md", "CHANGELOG_EN.md")))
    require((folder / "release-notes.md").read_text(encoding="utf-8") == expected_notes, "Release notes differ from exact source")
    metadata["artifact_id"] = artifact["id"]  # In-memory receipt, never rewrite attested metadata.
    output(source_sha=metadata["source_sha"], apk_sha256=metadata["apk_sha256"],
           run_attempt=metadata["run_attempt"], artifact_id=artifact["id"])
    return metadata


def authorize(metadata: dict, destination: str, authorization: str) -> None:
    require(destination in {"actions-only", "source", "both"}, "Unknown release destination")
    if destination == "actions-only":
        return
    require(destination == "both" or not MONTHLY.fullmatch(metadata["version_name"]),
            "Monthly release requires both repositories")
    if os.environ.get("GITHUB_EVENT_NAME") == "workflow_run":
        event_path = os.environ.get("GITHUB_EVENT_PATH")
        require(os.environ.get("GITHUB_WORKFLOW") == "A13 Stable Release" and bool(event_path),
                "Automatic publication requires the trusted stable release workflow")
        incoming = json.loads(Path(event_path).read_text(encoding="utf-8")).get("workflow_run", {})
        require(destination == "both" and incoming.get("path") == WORKFLOW
                and incoming.get("event") == "workflow_run" and incoming.get("status") == "completed"
                and incoming.get("conclusion") == "success" and incoming.get("id") == metadata["run_id"]
                and incoming.get("run_attempt") == metadata["run_attempt"]
                and incoming.get("head_sha") == metadata["source_sha"] == os.environ.get("GITHUB_SHA"),
                "Automatic publication must use its own successfully verified signed build")
        return
    require(authorization == f"publish {metadata['version_name']} from {metadata['run_id']}",
            "Explicit version/build publication authorization is required for manual promotion")


def check_receipt(metadata: dict, env: dict = os.environ) -> None:
    expected = {"VERIFIED_SOURCE_SHA": "source_sha", "VERIFIED_APK_SHA256": "apk_sha256",
                "VERIFIED_RUN_ATTEMPT": "run_attempt", "VERIFIED_ARTIFACT_ID": "artifact_id"}
    require(all(env.get(key) == str(metadata[value]) for key, value in expected.items()), "Original verified candidate/attempt/artifact changed after verification")


def check_tag(repository: str, tag: str, sha: str, env: dict, *, must_exist: bool = False) -> bool:
    record = optional_api(f"repos/{repository}/git/ref/tags/{tag}", env=env)
    if record is None:
        require(not must_exist, "Expected release tag is missing")
        return False
    obj = record["object"]
    for _ in range(4):
        if obj["type"] != "tag":
            break
        obj = api(f"repos/{repository}/git/tags/{obj['sha']}", env=env)["object"]
    require(obj["type"] == "commit" and obj["sha"] == sha, "Existing tag points elsewhere; never move it")
    return True


def releases(repository: str, env: dict):
    for page in range(1, 101):
        records = api(f"repos/{repository}/releases?per_page=100&page={page}", env=env)
        yield from records
        if len(records) < 100:
            return
    raise ValueError("Release history exceeds bounded scan")


def find_release(repository: str, tag: str, metadata: dict, env: dict):
    found = None
    for record in releases(repository, env):
        if record["tag_name"] == tag:
            require(found is None, "Duplicate release for tag")
            found = record
        elif not record["draft"]:
            existing = record["tag_name"]
            if repository == DOWNLOAD:
                match = re.fullmatch(r"([0-9]+)-.+", existing)
                require(match is None or int(match[1]) < metadata["version_code"], "Xposed has a newer/equal versionCode")
            elif VERSION.fullmatch(existing):
                require(version_order(existing) < version_order(metadata["version_name"]),
                        "Source has a newer/equal version")
    return found


def check_release(record: dict, repository: str, tag: str, metadata: dict, folder: Path, env: dict, *, partial: bool = False) -> None:
    require(record.get("tag_name") == tag and record.get("target_commitish") == metadata["source_sha"]
            and record.get("name") == metadata["version_name"]
            and record.get("body") == (folder / "release-notes.md").read_text(encoding="utf-8")
            and record.get("prerelease") is False, "Existing release source/title/notes/state differ")
    files = RELEASE_FILES | {metadata["apk"]}
    assets = record.get("assets", [])
    names = [asset["name"] for asset in assets]
    require(len(names) == len(set(names)) and set(names) <= files
            and (partial and record["draft"] or set(names) == files), "Release has missing, duplicate, or unrelated assets")
    for asset in assets:
        local = folder / asset["name"]
        require(asset["size"] == local.stat().st_size and asset.get("digest") == "sha256:" + digest(local), "Same-name release asset has different bytes")
        binary = command("gh", "api", f"repos/{repository}/releases/assets/{asset['id']}",
                         "-H", "Accept: application/octet-stream", env=env)
        require(hashlib.sha256(binary).hexdigest() == digest(local), "Downloaded release asset differs from original candidate")


def publish_one(repository: str, tag: str, metadata: dict, folder: Path, env: dict, existing) -> None:
    sha = metadata["source_sha"]
    if existing is not None and not existing["draft"]:
        check_tag(repository, tag, sha, env, must_exist=True)
        summary(f"Already verified; unchanged: {existing['html_url']}")
        return
    if not check_tag(repository, tag, sha, env):
        if repository == REPO:
            api(f"repos/{repository}/git/refs", env=env, method="POST", body={"ref": f"refs/tags/{tag}", "sha": sha})
        else:
            command("git", "fetch", "--no-tags", f"https://github.com/{REPO}.git", sha)
            command("git", "-c", "credential.helper=", "-c", "credential.helper=!gh auth git-credential",
                    "push", f"https://github.com/{repository}.git", f"{sha}:refs/tags/{tag}", env=env)
    check_tag(repository, tag, sha, env, must_exist=True)
    record = existing or api(f"repos/{repository}/releases", env=env, method="POST", body={
        "tag_name": tag, "target_commitish": sha, "name": metadata["version_name"],
        "body": (folder / "release-notes.md").read_text(encoding="utf-8"), "draft": True, "prerelease": False})
    require(record.get("draft") is True, "Expected a draft release")
    check_release(record, repository, tag, metadata, folder, env, partial=True)
    present = {asset["name"] for asset in record.get("assets", [])}
    for name in sorted((RELEASE_FILES | {metadata["apk"]}) - present):
        command("gh", "api", f"https://uploads.github.com/repos/{repository}/releases/{record['id']}/assets?name={quote(name)}",
                "--method", "POST", "-H", "Content-Type: application/octet-stream", "--input", str(folder / name), env=env)
    ready = api(f"repos/{repository}/releases/{record['id']}", env=env)
    require(ready.get("draft") is True, "Draft state changed during upload")
    check_release(ready, repository, tag, metadata, folder, env)
    if repository == REPO or MONTHLY.fullmatch(metadata["version_name"]):
        current_main(sha)
    check_tag(repository, tag, sha, env, must_exist=True)
    api(f"repos/{repository}/releases/{record['id']}", env=env, method="PATCH", body={"draft": False, "prerelease": False, "make_latest": "true"})
    published = api(f"repos/{repository}/releases/tags/{tag}", env=env)
    require(published.get("id") == record["id"] and published.get("draft") is False, "Public release readback differs")
    check_release(published, repository, tag, metadata, folder, env)
    check_tag(repository, tag, sha, env, must_exist=True)
    require(api(f"repos/{repository}/releases/latest", env=env)["id"] == record["id"], "Stable release is not Latest")
    summary(f"Published and downloaded assets verified: {published['html_url']}; APK SHA-256 `{metadata['apk_sha256']}`")


def release_state(record: dict) -> dict:
    # Download counters and reactions may change while we verify the actual bytes.
    state = {key: record.get(key) for key in ("id", "tag_name", "target_commitish", "name", "body", "draft",
                                             "prerelease", "immutable", "published_at", "updated_at")}
    state["assets"] = sorted((asset["id"], asset["name"], asset["size"], asset.get("digest"))
                             for asset in record.get("assets", []))
    return state


def historical_releases(repository: str, tag: str, metadata: dict, env: dict) -> dict[int, dict]:
    history = {}
    for record in releases(repository, env):
        old = record["tag_name"]
        if old == tag:
            continue
        require(not record["draft"] and not record.get("immutable") and record.get("published_at"),
                f"Resolve draft, immutable or unpublished release {old} before finalization")
        if repository == DOWNLOAD:
            code, _, old = old.partition("-")
            require(code.isdecimal() and int(code) < metadata["version_code"], "Unexpected Xposed release code")
        require(VERSION.fullmatch(old) and version_order(old) < version_order(metadata["version_name"]),
                "Unknown or concurrent release. Stopping retention.")
        require(record["id"] not in history, "Release listing changed during pagination")
        history[record["id"]] = release_state(record)
    return history


def retain_month(repositories: list, metadata: dict, folder: Path, history: dict) -> None:
    sha = metadata["source_sha"]
    require(MONTHLY.fullmatch(metadata["version_name"]) and
            [repo for repo, _, _ in repositories] == [REPO, DOWNLOAD], "Retention needs a verified pair")
    keep = {}

    def check_pair() -> None:
        current_main(sha)
        for repo, tag, env in repositories:
            check_tag(repo, tag, sha, env, must_exist=True)
            latest = api(f"repos/{repo}/releases/latest", env=env)
            require(release_state(latest) == keep[repo], "Latest release changed during retention")

    # A public release in one repository alone never authorizes deletion.
    for repo, tag, env in repositories:
        current = api(f"repos/{repo}/releases/latest", env=env)
        require(current["draft"] is False and current.get("published_at"), "Monthly release is not public")
        check_release(current, repo, tag, metadata, folder, env)
        keep[repo] = release_state(current)
        require(historical_releases(repo, tag, metadata, env) == history[repo], "Release inventory changed")
        for old in history[repo].values():
            require(old["id"] < current["id"] and old["published_at"] <= current["published_at"],
                    "Refusing to remove a newer release")
    for repo, tag, env in repositories:
        for identifier, old in history[repo].items():
            check_pair()
            endpoint = f"repos/{repo}/releases/{identifier}"
            require(release_state(api(endpoint, env=env)) == old, "Old release changed during retention")
            command("gh", "api", endpoint, "--method", "DELETE", "--silent", env=env)
            summary(f"Removed prior Release {repo} #{identifier} ({old['tag_name']}). Tag retained.")
    check_pair()
    for repo, _, env in repositories:
        require([record["id"] for record in releases(repo, env)] == [keep[repo]["id"]],
                "Release retention incomplete. Retry the original signed candidate.")


def publish(metadata: dict, folder: Path, destination: str) -> None:
    authorize(metadata, destination, os.environ.get("RELEASE_AUTHORIZATION", ""))
    check_receipt(metadata)
    environment_policy("release-publishing")
    require(destination != "actions-only", "actions-only cannot enter publishing")
    repositories = [(REPO, metadata["version_name"], dict(os.environ))]
    if destination == "both":
        token = os.environ.get("A13_XPOSED_RELEASE_TOKEN")
        require(bool(token), "Missing A13_XPOSED_RELEASE_TOKEN in release-publishing")
        cross_env = dict(os.environ, GH_TOKEN=token)
        require(api(f"repos/{DOWNLOAD}", env=cross_env).get("permissions", {}).get("push") is True, "Xposed Contents/Workflows write permission is required")
        repositories.append((DOWNLOAD, f"{metadata['version_code']}-{metadata['version_name']}", cross_env))
    monthly = MONTHLY.fullmatch(metadata["version_name"])
    if monthly:
        current_main(metadata["source_sha"])
        release_history.finalized(metadata["source_sha"], metadata["version_name"])
    existing = {}
    history = {}
    for repository, tag, env in repositories:
        if monthly:
            history[repository] = historical_releases(repository, tag, metadata, env)
        check_tag(repository, tag, metadata["source_sha"], env)
        record = find_release(repository, tag, metadata, env)
        if record is not None:
            check_release(record, repository, tag, metadata, folder, env, partial=record["draft"])
        existing[repository] = record
    source = existing[REPO]
    if source is None or source["draft"]:
        current_main(metadata["source_sha"])
        latest = check_version_advance(metadata["version_name"], metadata["version_code"])
        require(release_history.check_transition(metadata["source_sha"], metadata["version_name"], latest),
                "Cannot publish a preparation commit")
    # Old main is accepted only for recovery after its unchanged source Release
    # has been fully verified. Exact successful CI is always required.
    main_ci(metadata["source_sha"])
    for repository, tag, env in repositories:
        try:
            if monthly:
                current_main(metadata["source_sha"])
            publish_one(repository, tag, metadata, folder, env, existing[repository])
        except Exception:
            if repository == DOWNLOAD:
                summary(f"PARTIAL SUCCESS: source Release retained. Xposed sync failed; retry promotion of original build {metadata['run_id']}. Do not rebuild, re-sign, move tags, or delete the source Release.")
            raise
    if monthly:
        retain_month(repositories, metadata, folder, history)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["check-pr", "preflight", "build", "cleanup", "candidate", "attest", "fetch", "publish"])
    parser.add_argument("--directory", type=Path)
    args = parser.parse_args()
    try:
        if args.command == "check-pr":
            check_pr(json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))["pull_request"])
        elif args.command == "preflight":
            preflight()
        elif args.command == "build":
            build()
        elif args.command == "cleanup":
            cleanup()
        elif args.command == "candidate":
            candidate(args.directory)
        elif args.command == "attest":
            attest(args.directory, json.loads((args.directory / "build-metadata.json").read_text(encoding="utf-8")))
        else:
            allow_unsigned = args.command == "fetch" and os.environ.get("GITHUB_EVENT_NAME") == "workflow_run"
            metadata = fetch_candidate(os.environ["BUILD_RUN_ID"], args.directory, allow_unsigned=allow_unsigned)
            if metadata is None:
                return 0
            destination = os.environ["RELEASE_DESTINATION"]
            authorize(metadata, destination, os.environ.get("RELEASE_AUTHORIZATION", ""))
            if args.command == "publish":
                publish(metadata, args.directory, destination)
            else:
                summary(f"Original {metadata['version_name']} ({metadata['version_code']}), build {metadata['run_id']}/attempt {metadata['run_attempt']}, artifact {metadata['artifact_id']}. Source `{metadata['source_sha']}`; APK SHA-256 `{metadata['apk_sha256']}`. Full provenance verified; destination {destination}.")
        return 0
    except (ValueError, OSError, KeyError, zipfile.BadZipFile) as error:
        # Exception types produced by external commands never include secrets.
        print(f"A13 release stopped: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
