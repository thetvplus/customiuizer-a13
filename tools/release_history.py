"""Verify the linear release chain and derive the sole permitted monthly commit."""
from __future__ import annotations

import re
import subprocess
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

if __package__:
    from .check_release_metadata import CALVER, MONTHLY, next_release, source_version, validate_metadata, version_order
    from .monthly_notes import GRADLE, LOGS, check_notes, sections
else:
    from check_release_metadata import CALVER, MONTHLY, next_release, source_version, validate_metadata, version_order
    from monthly_notes import GRADLE, LOGS, check_notes, sections

ROOT = Path(__file__).resolve().parents[1]
# The pre-policy root was cleaned after publication. Its APK still belongs to the old tag.
LEGACY_ROOT = "3e457309af0233c009fdeb23b288d710f912f595"
LEGACY_SOURCE = "f26f97f57c08fb6e6296aed98b8abd0ee2ac8651"


def git(*args: str, data: bytes | None = None) -> str:
    result = subprocess.run(["git", "--no-replace-objects", *args], cwd=ROOT, input=data, capture_output=True)
    if result.returncode:
        raise ValueError(f"Cannot verify release history ({' '.join(args)})")
    return result.stdout.decode("utf-8")


def version(sha: str) -> tuple[str, int]:
    return source_version(git("show", f"{sha}:{GRADLE}"))


def logs(sha: str) -> dict[str, str]:
    return {name: git("show", f"{sha}:{name}") for name in LOGS}


def parent(sha: str, name: str) -> str:
    title, parents = git("show", "-s", "--format=%s%n%P", sha).splitlines()
    if not re.fullmatch(rf"Release {re.escape(name)}(?: \(#[0-9]+\))?", title) or " " in parents:
        raise ValueError(f"Expected a linear Release {name} commit at {sha}")
    return parents


def published(sha: str, name: str) -> str:
    tag = git("rev-parse", "--verify", f"refs/tags/{name}^{{commit}}").strip()
    expected = LEGACY_SOURCE if sha == LEGACY_ROOT and name == "r2612.2" else sha
    if tag != expected:
        raise ValueError(f"{name} tag does not identify the published commit")
    return tag


@dataclass(frozen=True)
class Month:
    name: str
    stage: str
    daily: str
    base: str
    final: str

    @property
    def backup(self) -> str:
        return f"recovery/{self.name}/{self.final}"


def month_base(daily: str, name: str, code: int, new: dict[str, str]) -> str:
    if not MONTHLY.fullmatch(name) or git("rev-parse", "--is-shallow-repository").strip() != "false":
        raise ValueError("A monthly version and complete repository history are required")
    if not daily:
        raise ValueError("Missing daily series")
    latest, _ = version(daily)
    match = CALVER.fullmatch(latest)
    if not match or not match[2] or not latest.startswith(name + "."):
        raise ValueError("Monthly preparation must directly follow its last daily release")
    check_notes(latest, logs(daily), new)

    base = daily
    for number in range(int(match[2]), 0, -1):
        expected = f"{name}.{number}"
        actual, previous_code = version(base)
        if actual != expected or previous_code >= code:
            raise ValueError(f"Missing {expected} or non-increasing versionCode")
        published(base, actual)
        code = previous_code
        previous = parent(base, actual)
        if not previous:
            if base != LEGACY_ROOT:
                raise ValueError("Refusing to replace an unrecognized root")
            base = ""
            break
        base = previous
    if base:
        anchor, anchor_code = version(base)
        if version_order(anchor) >= version_order(name + ".1") or anchor_code >= code:
            raise ValueError("Unexpected monthly boundary")
        published(base, anchor)
    # A valid boundary commit alone cannot prove that older finals survived.
    unmerged = [f"--no-merged={base}"] if base else []
    for tag in git("tag", "--list", *unmerged, "r????").splitlines():
        if MONTHLY.fullmatch(tag) and tag < name:
            raise ValueError(f"Prior monthly tag {tag} would be lost from main")
    return base


def is_preparation(previous: str, name: str) -> bool:
    return bool(previous and version(previous)[0].startswith(name + "."))


def plan(stage: str, *, write: bool = False) -> Month:
    new = logs(stage)
    name, code = validate_metadata(git("show", f"{stage}:{GRADLE}"), new)
    daily = parent(stage, name)
    base = month_base(daily, name, code, new)

    # Keep the reviewed tree, author, committer and timestamps. Old signatures do
    # not cover the new parent. Hash the exact same bytes again before signing.
    headers = git("cat-file", "commit", stage).split("\n\n", 1)[0].splitlines()
    identity = [line for line in headers if line.startswith(("author ", "committer "))]
    if len(identity) != 2 or not headers[0].startswith("tree "):
        raise ValueError("Invalid preparation commit")
    body = [headers[0], *([f"parent {base}"] if base else []), *identity, "", f"Release {name}", ""]
    final = git("hash-object", "-t", "commit", *(["-w"] if write else []), "--stdin",
                data="\n".join(body).encode()).strip()
    return Month(name, stage, daily, base, final)


def finalized(sha: str, name: str) -> Month:
    stage = git("rev-parse", "--verify", f"refs/remotes/origin/recovery/{name}/{sha}^{{commit}}").strip()
    month = plan(stage)
    if month.name != name or month.final != sha:
        raise ValueError("Final commit does not match the reviewed month, tree and parent")
    return month


def check_daily(previous: str, name: str, new: dict[str, str]) -> None:
    if not previous:
        raise ValueError("Daily releases require the previous release as sole parent")
    for filename, old in logs(previous).items():
        parts = sections(new[filename])
        if len(parts) < 2 or not parts[1].startswith("## " + name) or parts[2:] != sections(old)[1:]:
            raise ValueError(f"{filename} must add one release and preserve older records")


def check_pr(base: str, title: str) -> tuple[str, int, str]:
    previous, old_code = version(base)
    source = published(base, previous)
    new = logs("HEAD")
    name, code = validate_metadata(git("show", f"HEAD:{GRADLE}"), new)
    if title != f"Release {name}" or code <= old_code:
        raise ValueError("Use a draft PR until the release title, version and increased versionCode are ready")
    if MONTHLY.fullmatch(name):
        month_base(base, name, code, new)
    else:
        expected = next_release(previous, datetime.now(timezone.utc).date())
        if name != expected:
            raise ValueError(f"Expected {expected} for the current UTC month")
        check_daily(base, name, new)
    return previous, old_code, source


def check_transition(sha: str, name: str, latest: str) -> bool:
    """False means a valid monthly preparation awaiting explicit dispatch."""
    previous = parent(sha, name)
    ready = True
    if MONTHLY.fullmatch(name):
        if is_preparation(previous, name):
            month = plan(sha)
            ready = False
        else:
            month = finalized(sha, name)
        previous = month.daily
    else:
        new = logs(sha)
        validate_metadata(git("show", f"{sha}:{GRADLE}"), new, name)
        check_daily(previous, name, new)
    if published(previous, version(previous)[0]) != latest:
        raise ValueError("Previous main commit differs from the latest published source")
    return ready
