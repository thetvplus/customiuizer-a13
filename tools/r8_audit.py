#!/usr/bin/env python3
"""Static R8/ProGuard/dependency audit for A13.

This tool does not execute Gradle or R8. It reads the committed
`proguard-rules.pro` and `build.gradle.kts` to surface:

- keep rules
- minification/shrinkResources settings per build type
- `implementation` dependencies
- packaging excludes (resource filters)
- reflection/Xposed entry retention

Output is deterministic JSON/Markdown.
"""
from __future__ import annotations

import argparse
import json
import re
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Optional


@dataclass
class R8AuditReport:
    build_file: str
    proguard_file: str
    build_types: dict[str, dict[str, object]]
    keep_rules: list[str]
    implementation_dependencies: list[str]
    packaging_excludes: list[str]
    packaging_merges: list[str]
    xposed_entry_retained: bool
    hooker_retained: bool

    def to_json(self, indent: int = 2) -> str:
        return json.dumps(asdict(self), indent=indent, ensure_ascii=False, sort_keys=True)

    def to_markdown(self) -> str:
        lines = ["# R8 / ProGuard Audit", ""]
        lines += ["## Build types", "| Type | minify | shrinkResources | debuggable |", "|---|---|---|---|"]
        for name, cfg in sorted(self.build_types.items()):
            lines.append(
                f"| {name} | {cfg.get('minify', '?')} | {cfg.get('shrink', '?')} | {cfg.get('debuggable', '?')} |"
            )
        lines += ["", "## Implementation dependencies", ""]
        for dep in self.implementation_dependencies:
            lines.append(f"- `{dep}`")
        lines += ["", "## Keep rules", ""]
        for rule in self.keep_rules:
            lines.append(f"- `{rule}`")
        lines += ["", "## Packaging excludes", ""]
        for e in self.packaging_excludes:
            lines.append(f"- `{e}`")
        lines += ["", "## Packaging merges", ""]
        for e in self.packaging_merges:
            lines.append(f"- `{e}`")
        lines += ["", "## Reflection / Xposed entry", "", f"- XposedModule retained: {self.xposed_entry_retained}"]
        lines.append(f"- Hooker retained: {self.hooker_retained}")
        return "\n".join(lines)


def _strip_comment(line: str) -> str:
    if "#" in line:
        return line[: line.index("#")].strip()
    return line.strip()


def _parse_proguard(path: Path) -> list[str]:
    rules: list[str] = []
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = _strip_comment(raw)
        if line:
            rules.append(line)
    return rules


def _parse_build_types(text: str) -> dict[str, dict[str, object]]:
    # Only inspect the buildTypes DSL. Signing configs and named tasks also use create/getByName.
    def block(start: int) -> str:
        depth = 1
        for end in range(start, len(text)):
            depth += (text[end] == "{") - (text[end] == "}")
            if depth == 0:
                return text[start:end]
        raise ValueError("Unclosed Gradle block")

    section = re.search(r"\bbuildTypes\s*\{", text)
    if not section:
        return {}
    text = block(section.end())
    properties = {"minify": "isMinifyEnabled", "shrink": "isShrinkResources",
                  "debuggable": "isDebuggable", "crunchPngs": "isCrunchPngs"}
    variants = {}
    aliases = {}
    for decl in re.finditer(r'(?m)^[ \t]*(?:(?:val|var)\s+(\w+)\s*=\s*)?(?:getByName|create)\("([^"]+)"\)(\s*\{)?', text):
        alias, name, body = decl.groups()
        aliases[alias or name] = name
        variants[name] = block(decl.end()) if body else ""
    for shared in re.finditer(r"for\s*\(\s*(\w+)\s+in\s+listOf\(([^)]+)\)\s*\)\s*\{", text):
        body = block(shared.end())
        for alias in shared[2].split(","):
            name = aliases[alias.strip()]
            variants[name] += "\n" + body
    return {name: {key: bool(re.search(rf"\b{prop}\s*=\s*true\b", body))
                   for key, prop in properties.items()} for name, body in variants.items()}


def _parse_dependencies(text: str) -> list[str]:
    deps: list[str] = []
    for line in text.splitlines():
        m = re.search(r'implementation\(([^)]+)\)', line)
        if m:
            deps.append(m.group(1).strip().strip('"').strip('"').strip('`').strip('"'))
    return deps


def _parse_packaging(text: str) -> tuple[list[str], list[str]]:
    excludes: list[str] = []
    merges: list[str] = []
    # Merge rules
    for m in re.finditer(r'merges\s*\+?=\s*setOf\((.*?)\)', text, re.S):
        merges += [s.strip().strip('"') for s in m.group(1).split(",") if s.strip()]
    for m in re.finditer(r'merges\s*\+?=\s*"([^"]+)"', text):
        merges.append(m.group(1))
    # Exclude rules
    for m in re.finditer(r'excludes\s*\+?=\s*setOf\((.*?)\)', text, re.S):
        excludes += [s.strip().strip('"') for s in m.group(1).split(",") if s.strip()]
    for m in re.finditer(r'excludes\s*\+?=\s*"([^"]+)"', text):
        excludes.append(m.group(1))
    return excludes, merges


def audit(build_gradle: Path, proguard: Path) -> R8AuditReport:
    gradle_text = build_gradle.read_text(encoding="utf-8")
    proguard_rules = _parse_proguard(proguard)
    build_types = _parse_build_types(gradle_text)
    deps = _parse_dependencies(gradle_text)
    excludes, merges = _parse_packaging(gradle_text)

    return R8AuditReport(
        build_file=str(build_gradle),
        proguard_file=str(proguard),
        build_types=build_types,
        keep_rules=proguard_rules,
        implementation_dependencies=deps,
        packaging_excludes=excludes,
        packaging_merges=merges,
        xposed_entry_retained=any(
            "extends io.github.libxposed.api.XposedModule" in r for r in proguard_rules
        ),
        hooker_retained=any(
            "XposedInterface$Hooker" in r for r in proguard_rules
        ),
    )


def main() -> None:
    parser = argparse.ArgumentParser(description="R8 / ProGuard static audit")
    parser.add_argument("--build-gradle", type=Path, default=Path("app/build.gradle.kts"))
    parser.add_argument("--proguard", type=Path, default=Path("app/proguard-rules.pro"))
    parser.add_argument("--json", type=Path, default=None)
    parser.add_argument("--md", type=Path, default=None)
    args = parser.parse_args()

    result = audit(args.build_gradle, args.proguard)
    out = result.to_json()
    if args.json:
        args.json.write_text(out, encoding="utf-8")
    else:
        print(out)

    if args.md:
        args.md.write_text(result.to_markdown(), encoding="utf-8")


if __name__ == "__main__":
    main()
