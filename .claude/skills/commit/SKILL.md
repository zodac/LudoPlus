---
name: commit
description: Make a git commit in this repo - the required "[Category] Short description" subject, the category list and what never to commit. Use for every commit.
---

# Committing

1. Before the first commit of a session, check `git config user.name`/`user.email` match the author of the maintainer's
   recent commits (`git log -10 --format='%an <%ae>' | sort | uniq -c`). The maintainer's git email differs from their
   Claude account's, so never compare against the account's email. Ask only if they don't match.
2. Stage only what the task changed. Never stage `RELEASE_NOTES.md` unless the maintainer agreed to its change in
   this conversation. Never commit scratch tests, debug colours (`grep` for `Color.Green`/`Magenta` after art work), or
   anything under `assets/` (except `assets/full-description.txt`).
3. Subject: `[Category] Short description`, enforced by `.githooks/commit-msg` (enable per clone with
   `scripts/install-git-hooks.sh`). Later lines are free-form. No attribution trailers: `"attribution": false` in
   `.claude/settings.json` turns them off.
4. Never push unless asked.

## Categories

The category is what `scripts/release-changelog.sh` groups a release's changes under. Reuse one where it fits rather
than inventing a near-duplicate. If none fits, pick a short, specific new one, **add it to this table in the same
commit**, and tell the user so they can rename it before it spreads.

| Category         | Covers                                                                  |
|------------------|-------------------------------------------------------------------------|
| `[Achievements]` | Achievement rules, the achievements list and unlock banners             |
| `[Ads]`          | The play app's ad banner - AdMob, consent, where it shows               |
| `[AI]`           | Claude's set-up - CLAUDE.md, skills, hooks, reference docs, the sandbox |
| `[CI]`           | GitHub workflows, release pipeline, git hooks and changelog scripts     |
| `[Dependencies]` | Version bumps - libraries, SDK, JDK, sandbox pins, actions              |
| `[Game Mode]`    | Game modes and modifiers - adding or changing one, with its rules       |
| `[Gameplay]`     | The game screen - board, pawns, die, player header - and the rules      |
| `[Game Over]`    | The end-of-game results page and its celebration                        |
| `[Icon]`         | The app's launcher icon                                                 |
| `[Leaderboard]`  | The Leaderboard (fastest wins) and the game records behind it           |
| `[Netplay]`      | Playing across phones online - the relay, the lobby, the protocol       |
| `[Performance]`  | Start-up, loading, storage and frame cost across the app                |
| `[Play Games]`   | Google Play Games Services - sign-in, online sync, cloud save, Sidekick |
| `[Project]`      | Repo-wide setup that isn't any one feature (tooling, docs, skills)      |
| `[Purchases]`    | The in-app purchases - Play Billing, the entitlements, the offers       |
| `[Release]`      | Version bumps and the release notes (`RELEASE_NOTES.md`)                |
| `[Sandbox]`      | The sandbox and its emulator tooling (`ai-sandbox-configuration/`)      |
| `[Settings]`     | The Settings screen and the preferences behind it                       |
| `[Stability]`    | Crash fixes and hardening across the app - bad input, I/O, threads      |
| `[Statistics]`   | The Statistics screen - per-player cards, a page per mode and Combined  |
| `[Styles]`       | The Styles screen and the art - board, pawns, die, backgrounds          |
| `[UI]`           | App-wide layout and navigation - main menu, shared chrome, dialogs      |

A change that applies to every mode goes under its own area (`[Gameplay]`, `[Achievements]`), not `[Game Mode]`.
