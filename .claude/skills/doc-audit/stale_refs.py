"""Lists names in backticks in the Claude docs that no longer appear anywhere in the repo.

Two checks, over `.claude/*.md` and `.claude/skills/*/SKILL.md`:

- paths: a backticked token with a `/` or a known file extension that no tracked file matches;
- names: a backticked identifier (6+ characters) that appears in no tracked file outside `.claude` and the Markdown.

Library and platform API names, placeholders, and runtime paths show up too: `known.txt` beside this script lists the
ones already triaged. Run from the repo root: `python3 -I .claude/skills/doc-audit/stale_refs.py`.
"""

import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path.cwd()
HERE = pathlib.Path(__file__).resolve().parent
SKIP_EXT = (".png", ".webp", ".jpg", ".ttf", ".otf", ".ogg", ".mp4", ".jar", ".jks", ".keystore", ".gz", ".zip")
FILE_EXT = re.compile(r"\.(md|kt|kts|sh|toml|json|ya?ml|xml|properties|py|txt|pro|js)$")


def tracked() -> list[str]:
    return subprocess.run(["git", "ls-files", "--cached", "--others", "--exclude-standard"], capture_output=True, text=True, check=True).stdout.splitlines()


def main() -> int:
    if not (ROOT / ".claude").is_dir():
        print("Run from the repo root.", file=sys.stderr)
        return 2
    files = tracked()
    corpus = []
    for name in files:
        if name.startswith(".claude/") or name.endswith(".md") or name.endswith(SKIP_EXT):
            continue
        try:
            corpus.append((ROOT / name).read_text(errors="ignore"))
        except (IsADirectoryError, FileNotFoundError):
            continue
    text = "\n".join(corpus)
    known = {line.strip() for line in (HERE / "known.txt").read_text().splitlines() if line.strip() and not line.startswith("#")}

    docs = sorted(ROOT.glob(".claude/*.md")) + sorted(ROOT.glob(".claude/skills/*/SKILL.md"))
    found = 0
    for doc in docs:
        rel = doc.relative_to(ROOT)
        seen = set()
        for span in re.findall(r"`([^`\n]+)`", doc.read_text()):
            token = span.strip()
            # A path: has a slash or a file extension, and isn't a URL, a glob, or a placeholder.
            if " " not in token and ("/" in token or FILE_EXT.search(token)) and not re.search(r"://|[*{<…]|\.\.\.", token):
                path = token.split(":")[0]
                if path in known or path in seen:
                    continue
                seen.add(path)
                if "/" in path:
                    # A path from the root, or a package or partial path (`model/`, `ui/game/LudoBoard`).
                    hit = any(path.strip("/") in f for f in files)
                else:
                    hit = any(f == path or f.endswith("/" + path) for f in files)
                if not hit and not (ROOT / path).exists():
                    print(f"{rel}: path `{token}`")
                    found += 1
                continue
            for name in re.findall(r"\b[A-Za-z_][A-Za-z0-9_]{5,}\b", token):
                if name in known or name in seen:
                    continue
                seen.add(name)
                if name not in text:
                    print(f"{rel}: name `{name}`")
                    found += 1
    print(f"{found} to triage", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
