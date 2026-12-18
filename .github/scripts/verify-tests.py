"""Cross-check the selected sources against Surefire and Node 24 JUnit reports."""

from collections import Counter
import os
from pathlib import Path
import re
import sys
from xml.etree import ElementTree as ET


ROOT = Path(__file__).resolve().parents[2]
TARGET = ROOT / "backend/target"
JAVA = ROOT / "backend/src/test/java"
PROFILES = {"unit": ("unit",), "ci-integration": ("h2", "postgres", "api")}
ROUTES = {"unit", "integration", "api", "lab", "acceptance", "e2e", "legacy"}
NODE = {"frontend": ROOT / "frontend/tests", "iam": ROOT / "tools/iam"}


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def summary(line):
    print(line)
    if "GITHUB_STEP_SUMMARY" in os.environ:
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as out:
            print(line, file=out)


def java_sources():
    """One class per *Tests.java. Routing tags belong on the class only."""
    suites = {}
    for path in JAVA.rglob("*.java"):
        source = path.read_text(encoding="utf-8")
        if not path.name.endswith("Tests.java"):
            require(not re.search(r"@(?:[\w.]+\.)?(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b", source),
                    f"Unclassified test, use *Tests.java: {path}")
            continue
        declaration = re.search(rf"\bclass\s+{path.stem}\b", source)
        require(declaration, f"Class name must match filename: {path}")
        header = source[:declaration.start()]
        tags = re.findall(r'^[ \t]*@Tag\("([\w-]+)"\)[ \t]*$', header, re.M)
        require(len(tags) == len(re.findall(r"@(?:[\w.]+\.)?Tags?\s*\(", source)),
                f'Use one @Tag("...") per line on the class only: {path}')
        tags = set(tags)
        routes = tags & ROUTES
        db = tags & {"h2", "postgres"}
        require(len(routes) == 1, f"Missing or conflicting test classification: {path}")
        route = routes.pop()
        require(len(db) == (1 if route == "integration" else 0), f"Invalid database tags: {path}")
        require("quarantine" not in tags, f"Use an explicit route with documented evidence: {path}")
        name = ".".join(path.relative_to(JAVA).with_suffix("").parts)
        suites[name] = db.pop() if db else route
    return suites


def node_sources():
    files = {}
    for group, folder in NODE.items():
        for path in folder.rglob("*"):
            if not path.is_file() or path.suffix not in {".js", ".mjs", ".cjs", ".ts", ".tsx", ".jsx"}:
                continue
            if path.relative_to(folder).parts[0] in {"lab", "acceptance", "e2e", "legacy"}:
                continue
            if path.parent == folder and path.name.endswith(".test.mjs"):
                files[path.resolve()] = group
            elif re.search(r"\.(test|spec)\.", path.name) or "node:test" in path.read_text(encoding="utf-8"):
                raise SystemExit(f"Unclassified Node test, use {folder}/*.test.mjs: {path}")
    return files


def outcome(case):
    require(case.get("name", "").strip(), "Unnamed test case")
    states = [tag for tag in ("failure", "error", "skipped") if case.find(tag) is not None]
    require(len(states) <= 1, f"Conflicting results: {case.get('name')}")
    return states[0] if states else "passed"


def verify_java(profile, totals):
    directory = TARGET / ("surefire-unit" if profile == "unit" else "surefire-reports")
    expected = {name: group for name, group in java_sources().items() if group in totals}
    for path in directory.glob("TEST-*.xml"):
        suite = ET.parse(path).getroot()
        name = suite.get("name")
        require(suite.tag == "testsuite" and name in expected and path.name == f"TEST-{name}.xml",
                f"Unexpected or duplicate suite: {path}")
        cases = suite.findall("testcase")
        require(cases and all(case.get("classname") == name for case in cases), f"Invalid cases: {path}")
        result = Counter(map(outcome, cases))
        actual = (len(cases), result["failure"], result["error"], result["skipped"])
        declared = tuple(int(suite.attrib[key]) for key in ("tests", "failures", "errors", "skipped"))
        # Independent runner totals include all parameterized invocations.
        report = (directory / f"{name}.txt").read_text(encoding="utf-8")
        match = re.search(r"Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)", report)
        require(match and actual == declared == tuple(map(int, match.groups())), f"Count mismatch: {path}")
        totals[expected.pop(name)].update(result)
    require(not expected, f"Missing Surefire reports: {sorted(expected)}")


def verify_node(path, totals):
    expected = node_sources()
    parser = ET.XMLParser(target=ET.TreeBuilder(insert_comments=True))
    root = ET.parse(path, parser=parser).getroot()
    require(root.tag == "testsuites", f"Invalid Node report: {path}")
    seen = set()
    cases = root.findall(".//testcase")
    for case in cases:
        source = Path(case.attrib["file"]).resolve()
        require(source in expected, f"Unexpected Node suite: {source}")
        # Node emits a synthetic passing testcase for a file registering no tests.
        require(Path(case.attrib["name"]).name != source.name, f"No tests registered: {source}")
        totals[expected[source]][outcome(case)] += 1
        seen.add(source)
    require(seen == expected.keys(), f"Missing Node suites: {expected.keys() - seen}")
    stats = {}
    for child in root:
        if child.tag is ET.Comment and (match := re.fullmatch(r"\s*(\w+) (\d+)\s*", child.text)):
            stats[match[1]] = int(match[2])
    result = sum(totals.values(), Counter())
    require(stats["tests"] == len(cases) and stats["pass"] == result["passed"]
            and stats["fail"] + stats["cancelled"] == result["failure"] + result["error"]
            and stats["skipped"] + stats["todo"] == result["skipped"], "Node totals disagree with XML")


def coverage():
    site = TARGET / "site/jacoco-unit"
    require((site / "index.html").stat().st_size, "Empty JaCoCo HTML")
    report = ET.parse(site / "jacoco.xml").getroot()
    for metric in ("LINE", "BRANCH"):
        data = report.find(f"counter[@type='{metric}']")
        require(data is not None, f"Missing JaCoCo {metric}")
        covered, missed = int(data.attrib["covered"]), int(data.attrib["missed"])
        total = covered + missed
        require(total > 0 and min(covered, missed) >= 0, f"Invalid JaCoCo {metric}")
        summary(f"- {metric}: {covered}/{total} ({covered / total:.2%})")


def main(profile):
    if profile == "classify":
        inventory = Counter(java_sources().values())
        print("Java test classes:", dict(sorted(inventory.items())))
        for groups in PROFILES.values():
            for group in groups:
                require(inventory[group], f"Empty Java group: {group}")
        return
    groups = NODE if profile == "node" else PROFILES[profile]
    totals = {group: Counter() for group in groups}
    if profile == "node":
        verify_node(sys.argv[2], totals)
    else:
        verify_java(profile, totals)
    summary(f"### {profile}")
    for group, result in totals.items():
        summary(f"- {group}: {result.total()} tests, {result['passed']} passed, "
                f"{result['failure']} failed, {result['error']} errors, {result['skipped']} skipped")
    require(all(r.total() == r["passed"] > 0 for r in totals.values()), "Empty or incomplete test group")
    if profile == "unit":
        coverage()


if __name__ == "__main__":
    main(sys.argv[1])
