---
name: doc-audit
description: Audit the Claude docs (.claude/*.md, the skills, CLAUDE.md) for stale references, broken section links, history-only text, and status lines that disagree, then fix them and trim for tokens. Use after a large refactor or rename, when a phase finishes, or when asked to review or refresh the docs.
---

# Auditing the Claude docs

The docs drift with every feature commit. Two scripts find what's mechanical; the rest is a read. Run from `/work`.

## 1. The scans

```sh
python3 -I .claude/skills/doc-audit/stale_refs.py     # backticked names and paths no tracked file has
python3 -I .claude/skills/doc-audit/section_refs.py   # `DOC.md`, "Section" whose section is gone (docs and code)
```

- **Triage each `stale_refs.py` hit** against the code (`git grep`, `git log -S<name>` to find a rename):
    - renamed or moved: point the doc at the new name;
    - gone: rewrite the sentence for what the code does now, or drop it;
    - fine (a library or platform API, a config key, a placeholder, planned code, an output path): add it to
        `known.txt`, one per line.
- **A broken section reference**: point it at the heading that now holds the subject, or reword. A rename of a heading
    means searching the code too (the script does).
- A renamed or moved package (`git show --stat <commit>` for `{old => new}`) leaves class names intact, so the docs
    survive it; a renamed class or a deleted helper doesn't.

## 2. The read

List each doc's headings (`grep -n '^#' <doc>`) and read what the change touched; for a full audit, read them all.

- **Status that disagrees.** Phase status in `IMPLEMENTATION.md`, `CLAUDE.md`'s project section, and each feature
    doc's bold first line (`PLAY_GAMES.md`, `PURCHASES.md`, `ADS.md`, `NETPLAY.md`, `PUBLISHING.md`'s "Done") must tell
    the same story. Settle a conflict from the code or the git history, never by picking one doc.
- **Forward-looking words that have come true**: `grep -n -E "not yet|until Phase|comes in Phase|for now|will" .claude/*.md`.
- **Counts and lists** checked against the code: achievements per category, styles, modes, house rules, string key
    prefixes, test names.
- **History-only text**: dates of decisions superseded since, "was X until", what DiceFive had. Keep a date where it
    marks the maintainer's decision (so it isn't undone), a stored id or saved format's compatibility note, and why
    something is the way it is. Drop the rest.
- **Plans for built work** ("to build", "the plan as it was"): replace with what was built, or a pointer to the doc that
    describes it.
- **Duplication**: one subject, one home. The other docs point to it.

## 3. Rules while editing

- Edit/Write first; a script only for bulk changes, failing when a pattern doesn't match (`CLAUDE.md`).
- Never touch `RELEASE_NOTES.md`. Leave the read-only paths (`ai-sandbox`, `.claude/settings.json`, `.claude/hooks`).
- British spelling, Oxford commas, "tiles" in anything a player sees.
- Keep `CLAUDE.md`'s reference-doc table true to each doc's contents.

## 4. Verify and report

```sh
python3 -I .claude/skills/doc-audit/stale_refs.py && python3 -I .claude/skills/doc-audit/section_refs.py
.github/scripts/lint_and_tests.sh markdown
```

Both scans at 0, and markdownlint clean (150-character lines). Report each fact that was wrong and what it is now,
the size before and after (`wc -c .claude/*.md .claude/skills/*/SKILL.md`), and anything outside the docs that's stale
(the privacy policy, `README.md`) for the maintainer. Commit under `[AI]`.
