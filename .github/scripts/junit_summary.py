"""Prints a Markdown summary of JUnit XML reports: junit_summary.py TITLE GLOB..."""

import glob
import sys
import xml.etree.ElementTree as ET


def main() -> None:
    title, *patterns = sys.argv[1:]
    cases = []
    for pattern in patterns:
        for path in sorted(glob.glob(pattern, recursive=True)):
            for case in ET.parse(path).getroot().iter("testcase"):
                problem = next((case.find(tag) for tag in ("failure", "error") if case.find(tag) is not None), None)
                state = "failed" if problem is not None else "skipped" if case.find("skipped") is not None else "passed"
                cases.append((state, case.get("classname", "").rsplit(".", 1)[-1], case.get("name", ""), problem))

    def count(state: str) -> int:
        return sum(case[0] == state for case in cases)

    print(f"## {title}\n")
    if not cases:
        print("Test sonucu bulunamadı.")
        return
    print(f"{len(cases)} test: {count('passed')} geçti, {count('failed')} kaldı, {count('skipped')} atlandı.\n")
    for state, suite, name, problem in cases:
        if state == "failed":
            print(f"### {suite}: {name}\n\n```\n{(problem.text or problem.get('message') or '')[:2000]}\n```\n")
    print("<details><summary>Tüm testler</summary>\n")
    for state, suite, name, _ in cases:
        print(f"- {state}: {suite}, {name}")
    print("\n</details>")


main()
