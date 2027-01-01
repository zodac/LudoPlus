"""Lists references of the form `DOC.md`, "Section" whose section no longer exists in that doc.

Looks in the Claude docs, `README.md`, and the code (comments cite docs the same way). A section resolves to a heading
that starts with or contains it, or to a bold lead-in (`**Section`) in the doc. Run from the repo root:
`python3 -I .claude/skills/doc-audit/section_refs.py`.
"""

import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path.cwd()
REF = re.compile(r"`?([A-Z][A-Z_]*\.md)`?(?:'s)?,?\s*(?:section\s*)?\"([^\"\n]+)\"")
SEARCHED = re.compile(r"\.(md|kt|kts|sh|ya?ml|xml|properties|pro|js|py)$")


def main() -> int:
    docs = {p.name: p.read_text() for p in ROOT.glob(".claude/*.md")}
    heads = {name: [re.sub(r"^#+\s*", "", line).strip() for line in body.splitlines() if line.startswith("#")] for name, body in docs.items()}
    listed = subprocess.run(["git", "ls-files", "--cached", "--others", "--exclude-standard"], capture_output=True, text=True, check=True)
    files = listed.stdout.splitlines()
    found = 0
    for name in files:
        if not SEARCHED.search(name) or name.startswith("ai-sandbox/"):
            continue
        try:
            lines = (ROOT / name).read_text(errors="ignore").splitlines()
        except (IsADirectoryError, FileNotFoundError):
            continue
        for number, line in enumerate(lines, 1):
            for doc, section in REF.findall(line):
                if doc not in heads:
                    continue
                if any(h.startswith(section) or section in h for h in heads[doc]) or f"**{section}" in docs[doc]:
                    continue
                print(f'{name}:{number}: {doc}, "{section}"')
                found += 1
    print(f"{found} broken", file=sys.stderr)
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
