"""Compile search entries and persisted value types from the A13 preference pages."""
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

from tools.check_settings_coverage import A, APP, ROOT, detail_routes, directory_setting, is_group, visible_keys


def resource(value: str, kind: str = "string") -> str:
    if not re.fullmatch(rf"@{kind}/\w+", value):
        raise ValueError(f"Expected @{kind} resource, got {value!r}")
    return "R." + value[1:].replace("/", ".")


def key(node: ET.Element) -> str:
    value = node.attrib[A + "key"]
    if not re.fullmatch(r"\w+", value):
        raise ValueError(f"Invalid preference key {value!r}")
    return value


def visible(node: ET.Element) -> bool:
    return node.get(APP + "isPreferenceVisible") != "false"


def aliases(node: ET.Element, inherited=()):
    # Only explicitly indexed lists contribute option labels. Never index saved values.
    keyword = node.get(APP + "searchKeywords")
    if not keyword:
        return inherited
    entries = node.get(A + "entries")
    return inherited + ((keyword, entries) if entries else (keyword,))


def search_rows(group: ET.Element, path=(), inherited=()):
    """An empty heading labels following siblings. A nested group ends at its closing tag."""
    keywords = aliases(group, inherited)
    heading = ()
    for node in group:
        if not visible(node):
            continue
        title = node.get(A + "title")
        if is_group(node):
            section = (resource(title),) if title else ()
            if len(node):
                heading = ()
                yield from search_rows(node, path + section, keywords)
            else:
                heading = section
        elif title and node.get(A + "key") and node.get(APP + "child") != "true":
            yield key(node), resource(title), path + heading, aliases(node, keywords)


def generate(root: Path) -> str:
    src = root / "app/src/main"
    trees = {p.stem: ET.parse(p).getroot() for p in sorted((src / "res/xml").glob("prefs*.xml"))}
    arrays = ET.parse(src / "res/values/arrays.xml").getroot()

    def labels(refs):
        for ref in refs:
            if ref.startswith("@array/"):
                name = ref.removeprefix("@array/")
                items = arrays.findall(f"string-array[@name='{name}']/item")
                if not items:
                    raise ValueError(f"Missing search entries {ref}")
                for item in items:
                    yield resource(item.text.strip())
            else:
                yield resource(ref)

    routes = (src / "java/tv/withaibuild/customiuizer/SettingsPages.kt").read_text(encoding="utf-8")
    details = {entry: page for page, entry, _ in detail_routes(routes)}
    lines = [
        "// Generated from A13 preference XML. Do not edit.",
        "package tv.withaibuild.customiuizer.settings",
        "",
        "import tv.withaibuild.customiuizer.R",
        "import tv.withaibuild.customiuizer.utils.ModData",
        "",
    ]
    # Resolve group names once per locale. No XML or resource-name lookups during filtering.
    lines.append("internal fun searchIndex(text: (Int) -> String): List<ModData> = buildList {")
    seen = set()
    paths = {}

    def add(item, title, path, sub, page="0", parent="null", keywords=()):
        if item in seen:
            raise ValueError(f"Ambiguous search key {item}")
        seen.add(item)
        if path not in paths:
            paths[path] = f"path{len(paths)}"
            value = ' + "/" + '.join(f"text({part})" for part in path)
            lines.append(f"    val {paths[path]} = {value}")
        alias = ', ' + ' + " " + '.join(f"text({ref})" for ref in labels(keywords)) if keywords else ""
        lines.append(f'    add(ModData("{item}", text({title}), {paths[path]}, "{category}", {sub}, {page}, {parent}{alias}))')

    for link in trees["prefs_main"].find(f"*[@{A}key='prefs_cat']"):
        category = key(link)
        page = "prefs_" + category.removeprefix("pref_key_")
        root_title = resource(link.attrib[A + "title"])
        directory = trees.get(page + "_cat")
        if directory is not None:
            # Most directory rows are links. A local choice (e.g. launcher) is a setting in its own right.
            exposed = visible_keys(directory)
            for node in directory.iter():
                if directory_setting(node) and key(node) in exposed:
                    add(key(node), resource(node.attrib[A + "title"]), (root_title,), "null", keywords=aliases(node))
        for group in (trees[page],) if page == "prefs_various" else trees[page]:
            if not visible(group):
                continue
            sub = "null" if group is trees[page] else f'"{key(group)}"'
            prefix = (root_title,) if sub == "null" else (root_title, resource(group.attrib[A + "title"]))
            for item, title, section, keywords in search_rows(group):
                path = prefix + section
                add(item, title, path, sub, keywords=keywords)
                detail = details.pop(item, None)
                if detail:
                    for child, label, nested, tags in search_rows(trees[detail], inherited=keywords):
                        add(child, label, path + (title,) + nested, sub, f"R.xml.{detail}", f"text({title})", tags)
    if details:
        raise ValueError(f"Unreachable detail routes: {sorted(details)}")
    lines.extend(["    sortWith(ModData.displayOrder)", "}", ""])
    # Validate known storage types before replacing preferences, including hidden settings.
    types = {"CheckBoxPreferenceEx": "Boolean", "SeekBarPreference": "Int",
             "ListPreferenceEx": "String", "EditTextPreferenceEx": "String",
             "MultiSelectListPreference": "Set<*>"}
    persisted = {}
    for tree in trees.values():
        for node in tree.iter():
            kind = types.get(node.tag.rsplit(".", 1)[-1])
            if kind and A + "key" in node.attrib:
                name = key(node)
                if persisted.setdefault(name, kind) != kind:
                    raise ValueError(f"Conflicting storage types for {name}")
    lines.append("internal fun acceptsPreferenceValue(key: String, value: Any?): Boolean = when (key) {")
    for kind in sorted(set(persisted.values())):
        cases = [f'"{name}"' for name, value in sorted(persisted.items()) if value == kind]
        lines.append("    " + ",\n    ".join(cases) + f" -> value is {kind}")
    # Dynamic keys and historical A13 entries have no widget in the current XML.
    lines.extend(["    else -> true", "}", ""])
    return "\n".join(lines)


if __name__ == "__main__":
    output = Path(sys.argv[1])
    output.mkdir(parents=True, exist_ok=True)
    (output / "GeneratedSettings.kt").write_text(generate(ROOT), encoding="utf-8", newline="\n")
