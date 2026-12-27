"""Manual history transaction. Neither signing nor Release deletion belongs here."""
from __future__ import annotations

import json
import os
import shlex
import sys
import tempfile
from pathlib import Path

if __package__:
    from . import release_history as history, signed_release as release
else:
    import release_history as history
    import signed_release as release

MAIN = "refs/heads/main"


def push(remote: str, before: str, after: str, backup: str, stage: str, env: dict) -> None:
    ref = f"refs/heads/{backup}"
    release.command("git", "push", "--atomic", f"--force-with-lease={MAIN}:{before}",
                    f"--force-with-lease={ref}:", remote, f"{stage}:{ref}", f"{after}:{MAIN}", env=env)


def update(sha: str, authorization: str, key: str) -> None:
    name, code = history.version(sha)
    release.require(bool(release.MONTHLY.fullmatch(name)), "Expected a prepared or finalized month")
    rollback = authorization == f"rollback {name} from {sha}"
    release.require(rollback or authorization == f"finalize {name} from {sha}",
                    "Confirm the exact operation, month and current main SHA")
    release.current_main(sha)
    release.environment_policy("release-history")
    if not rollback:
        release.main_ci(sha)
    previous_commit = history.parent(sha, name)
    if history.is_preparation(previous_commit, name):
        month = history.plan(sha, write=not rollback)
    else:
        release.require(rollback, "Month is already finalized")
        month = history.finalized(sha, name)
    target = month.daily if rollback else month.final
    previous, previous_code = history.version(month.daily)
    source = release.check_version_advance(name, code)
    release.require(history.published(month.daily, previous) == source, "Latest source differs from daily head")
    release.check_tag(release.REPO, previous, source, dict(os.environ), must_exist=True)
    other = release.api(f"repos/{release.DOWNLOAD}/releases/latest")
    previous_tag = f"{previous_code}-{previous}"
    release.require(other["tag_name"] == previous_tag and other["target_commitish"] == source,
                    "Finish previous Xposed publication first")
    release.check_tag(release.DOWNLOAD, previous_tag, source, dict(os.environ), must_exist=True)
    for repository, tag in ((release.REPO, name), (release.DOWNLOAD, f"{code}-{name}")):
        release.require(release.optional_api(f"repos/{repository}/git/ref/tags/{tag}") is None
                        and release.optional_api(f"repos/{repository}/releases/tags/{tag}") is None,
                        "A release or tag exists. Recover the original candidate without moving main.")
    backup = f"repos/{release.REPO}/git/ref/heads/{month.backup}"
    existing = release.optional_api(backup)
    if existing or sha == month.final:
        release.require(existing and existing["object"]["sha"] == month.stage, "Recovery ref is absent or changed")
    release.summary(f"{name} · main `{sha}` → `{target}` · base `{month.base or 'root'}` · recovery `{month.backup}` at `{month.stage}`")
    release.current_main(sha)
    with tempfile.TemporaryDirectory() as folder:
        identity = Path(folder) / "key"
        identity.write_text(key.strip() + "\n", encoding="ascii")
        identity.chmod(0o600)
        hosts = Path(folder) / "known_hosts"
        hosts.write_text("".join(f"github.com {host}\n" for host in release.api("meta")["ssh_keys"]), encoding="ascii")
        ssh = shlex.join(["ssh", "-F", "/dev/null", "-i", str(identity), "-o", "IdentitiesOnly=yes",
                          "-o", "BatchMode=yes", "-o", "StrictHostKeyChecking=yes", "-o", f"UserKnownHostsFile={hosts}"])
        push(f"git@github.com:{release.REPO}.git", sha, target, month.backup, month.stage,
             dict(os.environ, GIT_SSH_COMMAND=ssh))
    release.current_main(target)
    release.require(release.api(backup)["object"]["sha"] == month.stage, "Verify remote recovery ref")
    release.summary("Daily history restored." if rollback else "History verified. Wait for fresh main CI before signing.")


def main() -> int:
    try:
        key = os.environ.pop("A13_HISTORY_DEPLOY_KEY", "")
        release.require(key.startswith("-----BEGIN OPENSSH PRIVATE KEY-----"), "Monthly deployment key required")
        release.require(os.environ.get("GITHUB_EVENT_NAME") == "workflow_dispatch"
                        and os.environ.get("GITHUB_WORKFLOW") == "A13 Monthly Release",
                        "Monthly history changes require manual dispatch")
        sha = release.native_source()
        event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))
        update(sha, event["inputs"]["authorization"], key)
        return 0
    except (ValueError, OSError, KeyError) as error:
        print(f"A13 monthly operation stopped: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
