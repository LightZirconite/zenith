#!/usr/bin/env python3
"""Writes what a new version brings, in plain French, from the commit titles since the last one.

    release_notes.py [PREVIOUS_COMMIT_OR_TAG] > notes.md

Only what the driver notices goes in: `feat:` (Nouveautés), `fix:` (Corrections), `perf:`
(Améliorations), and only commits that touch the apps (`app/`, `ios/`, `core/`, `core-ios/`, `web/`): the
data pipeline and the CI stay out, like `docs:`, `chore:`, `refactor:`, `test:` and merges. The
scope `feat(ios):` is dropped. Without a usable previous commit (the first iPhone build with this
script), the last Android version's tag stands in; without one either, only the last commit counts. The app reads the result with `core/ReleaseNotes` (the "what's new"
window), and it is the text of the GitHub release (Android) or of the iPhone source.
"""

import re
import subprocess
import sys

SECTIONS = (("feat", "Nouveautés"), ("fix", "Corrections"), ("perf", "Améliorations"))
APPS = ("app", "ios", "core", "core-ios", "web")
TITLE = re.compile(r"^(?P<type>[a-z]+)(\([^)]*\))?!?:\s*(?P<text>.+)$")


def git(*args: str) -> str:
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout


def known(rev: str) -> bool:
    if not rev:
        return False
    try:
        git("merge-base", "--is-ancestor", rev, "HEAD")
        return True
    except subprocess.CalledProcessError:
        return False


def main() -> int:
    previous = sys.argv[1] if len(sys.argv) > 1 else ""
    if not known(previous):
        try:
            previous = git("describe", "--tags", "--abbrev=0", "--match", "v0.1.*", "HEAD~1").strip()
        except subprocess.CalledProcessError:
            previous = ""
    span = f"{previous}..HEAD" if known(previous) else "HEAD~1..HEAD"
    try:
        titles = git("log", "--no-merges", "--format=%s", span, "--", *APPS).splitlines()
    except subprocess.CalledProcessError:
        titles = git("log", "-1", "--format=%s").splitlines()
    sys.stdout.write(sections(titles))
    return 0


def sections(titles: list[str]) -> str:
    found: dict[str, list[str]] = {}
    for title in reversed(titles):  # oldest first
        m = TITLE.match(title.strip())
        if not m:
            continue
        text = m.group("text").strip().rstrip(".")
        text = text[:1].upper() + text[1:]
        for kind, section in SECTIONS:
            if m.group("type") == kind and text not in found.setdefault(section, []):
                found[section].append(text)
    lines: list[str] = []
    for _, section in SECTIONS:
        items = found.get(section)
        if items:
            lines += [f"## {section}"] + [f"- {item}" for item in items] + [""]
    if not lines:
        lines = ["## Améliorations", "- Petites améliorations et corrections", ""]
    return "\n".join(lines)


if __name__ == "__main__":
    sys.exit(main())
