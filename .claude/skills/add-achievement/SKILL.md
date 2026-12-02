---
name: add-achievement
description: Add, change, retire, or rename an achievement end to end - the model entry and its permanent id, title and order rules, the tracker or engine rule and its tests, the audit in every mode and house rule, the icon, style locks, and the Play Games side (id, type, points budget, icon). Use for any change to the achievement catalogue.
---

# Adding or changing an achievement

The rules are in `DESIGN.md`, "Achievements"; the audit in `GAME_MODES_AUDIT.md`; the Play side in `PLAY_GAMES.md`,
"Achievements". This is the order to work in, and what each step touches. Agree the achievement's title, description,
category, and rule with the maintainer before building it.

## 1. The entry (`model/Achievement.kt`)

- **Constant** is the English title in snake case; **`id`** is that in lower case (`MY_FAVOURITE_SPOT`,
    `"my_favourite_spot"`). Permanent once released, and never one in `RETIRED_ACHIEVEMENT_IDS`.
- **Title** at most 38 characters (`MAX_ACHIEVEMENT_TITLE_LENGTH`): shorten it, never wrap or shrink. **Description**
    states the rule in two lines at most. Strings: `achievement_<id>_title`, `_description` (British spelling,
    "tiles" not "squares", banned words, Oxford comma).
- **Place** it by declaration order, which is display order: in its category, easiest first; a ladder's rungs together
    (Milestones: firsts, then a ladder at a time, Completionist last). Winning, Misfortune, Miscellaneous, and Easter
    Eggs are alphabetical by title (Cutlery Collector straight after Wooden Spoon).
- **Fields**: `counter` and `target` for a running total or streak; `visibility = HIDDEN` for Miscellaneous and Easter
    Eggs only (and every one of them); `countsTowardCompletion = false` for an Easter Egg; `progressStepSize` for a total
    that should announce more often than each quarter; `mode`/`isModeWin` for a mode's own; `notEarnableIn`,
    `impossibleIn`, `earnableWithHouseRules` from the audit (step 3).
- **A new counter** is an `AchievementCounter` with its stored id (permanent) and `CounterMerge` (`SUM` for a total
    across devices, `LATEST` for a streak).
- **The icon**: a branch in `ui/achievements/AchievementIcons.kt`'s `when` (the build fails without one), different
    from every other (Play rejects two the same).

## 2. The rule (`game/`)

- What one `GameState` and its event show goes in `AchievementTracker.observe` (pure, per game: made afresh for a game
    continued from its save); a game's start or resume in `AchievementEngine.atGameStart`/`atGameResume`; a counter
    reaching its target is `AchievementEngine.evaluate`'s, with nothing to add. Never judged at a call site.
- Player 1 (`mySeat`, the guest's seat online) earns it; every other seat is an opponent; the tutorial earns nothing.
- A counter moves as its event happens, never only at a game's end.
- **Tests** in `AchievementTrackerTest` or `AchievementEngineTest`, driven with `LudoEngine.applyRoll`/`applyDice` from a
    staged state, with the near misses that must not earn it. End to end through `GameViewModel` (`GameAchievementsTest`)
    when it depends on the screen's timing.

## 3. The audit (`GAME_MODES_AUDIT.md`)

For every mode, every house rule, teams, and Stop at first winner: can't be earned (`impossibleIn`), earned for free
or measuring something else (`notEarnableIn`, with a guard and a test), or unchanged. A game with any house rule earns
only those marked `earnableWithHouseRules`. **Prove each guard** by removing it and watching its test fail, one at a
time. Add its row to the audit doc. `AchievementModeTest` pins the sets.

## 4. What else counts achievements

- **Style locks**: a count lock is of every earned achievement, Easter Eggs included; none may exceed the number there
    are, nor 100 (`StyleRegistryTest`). Removing one can break a lock. An achievement that unlocks a style
    (`SpecificAchievement`) gets the star on its row and banner automatically.
- **`DESIGN.md`, "Achievements"**: the per-category counts and total ("110: 100 counted, 10 Easter Eggs"), and any rule
    worth a line. `UI_SCREENS.md` if the list or banners change.

## 5. Play Games (play flavour)

- **Id** (`online/PlayGamesIds.kt`): once any achievement has one, **every** achievement must (`PlayGamesIdsTest`), so
    a new one fails the gate until the maintainer has imported it in Play Console and copied its id from Get resources
    (`PLAY_GAMES.md`, "Play Console"). Export the import sheet with `scripts/export-play-console.sh`, hand the
    maintainer the zip, and say the gate waits on the id. Never invent an id.
- **Type and steps** follow `ProgressStyle` (`PlayGamesAchievements.kt`): cumulative is incremental, up to 10,000 steps.
    **Once published, type and steps never change**: a changed rule keeps them as published.
- **Points** (`PlayConsoleAchievements.kt`, testPlay): a tier for it in `playPointsTiers`. Every Easter Egg is 5,
    Completionist 100, and the total must be **exactly 2,000** (`PlayConsoleExportTest`), and it's already spent: propose
    to the maintainer which tier values or placements change to make room. Published points can't change.
- **Icon** of its own, which the export renders.

## 6. Retiring or renaming

- **Renaming** changes the title string only: the constant and id stay (as `PAYBACK` is Revenge Is Sweet).
- **Retiring**: remove the entry, add its id to `RETIRED_ACHIEVEMENT_IDS`, drop its strings, icon branch, tier, and Play id,
    and check the style locks and counts above. A published Play achievement can't be deleted: ask the maintainer.

## 7. Verify

The `test` skill's full gate (step 5's id aside, if waiting on the maintainer: say so). Render the row and banner
(`render` skill) when the title is long or the icon new, then the debug APK. Commit under `[Achievements]`.
