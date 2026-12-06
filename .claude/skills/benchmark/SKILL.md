---
name: benchmark
description: Measure frame cost without a device with the committed benchmark suite (dice, backgrounds, board paints, the board in each mode and pawn style, page openings), compare a before and an after, add a set-up, and find where the time goes. Use for a reported stutter or slow page, new or reworked art that draws every frame, or any performance change. Patterns and current costs are in .claude/BENCHMARKS.md.
---

# Measuring frame cost

Read `.claude/BENCHMARKS.md` first: it holds the patterns to keep and today's costs to compare against.

The benchmarks are committed Robolectric tests in `app/shared/src/androidHostTest/kotlin/net/zodac/ludoplus/benchmark/`,
so every measurement uses the same set-ups, warm-up, and statistics. The normal test runs leave them out
(`app/shared/build.gradle.kts`); they run only with `-Pbenchmark`, alone, in one JVM, never up to date.

## Running

```bash
# Everything: about 12 minutes in the sandbox.
./gradlew -q :app:shared:testAndroidHostTest -Pbenchmark
# One benchmark class.
./gradlew -q :app:shared:testAndroidHostTest -Pbenchmark --tests '*DiceBenchmark'
# Only some items: style ids, GameMode names, or page names, comma-separated, case ignored.
./gradlew -q :app:shared:testAndroidHostTest -Pbenchmark -Pbenchmark.only=metal_silver,HAUNTED_HOUSE,Styles
```

- `-Pbenchmark.runs=<n>`: measured passes after the warm-up pass (default 3). Each figure is the median over them.
- `-Pbenchmark.label=<name>`: writes `<Report>-<name>.txt`, so a before and an after sit side by side.
- Reports go to `app/shared/build/reports/benchmarks/<Report>.txt` and to the test's output. Read the files; don't
    hunt through the JUnit XML.
- Run it in the background (`run_in_background`), as a full run takes many minutes.

## What each measures

All on a 411x891dp phone at 3x (`PHONE`). Item names are what `-Pbenchmark.only` takes.

| Report | Class | What |
| --- | --- | --- |
| `DiceBenchmark` | `DiceBenchmark` | Every die: seven 54dp dice at rest (the row's capture alone), and a 72dp `GameDie` from its roll to 6 frames past its tumble. `_blank` is the harness alone |
| `BackgroundBenchmark` | `BackgroundBenchmark` | Every game background at 411x560dp, drawn as `TableBackgroundFill` draws it: its first frame ever (one sample, from the warm-up pass), then 60 frames with its decoration running |
| `BoardPaintBenchmark` | `BoardBenchmark` | Every board's one paint into its 1080px image, at 4 and 8 seats (in the app this is off the main thread, behind the page cover), and 16 of each pawn |
| `BoardFrameBenchmark` | `BoardBenchmark` | The 411dp `LudoBoard` in each `GameMode` (default art) and with each pawn style (Classic): first frame, at rest, and 120 frames through a pawn coming out and moving 3, with any ghost's drift after |
| `PageBenchmark` | `PageBenchmark` | Each page opened from the menu in the whole `LudoPlusApp`, from a fresh app on a menu left 3s (so its warm-ups run): the worst composition and layout of 45 frames after the tap, and the first 10 frames' together (the figures to judge by), then the worst capture against `replay`, the settled page captured again unchanged. Cold is each page's first opening in the process; warm, later ones |

## Before and after

1. On the unchanged code, run what the change touches with `-Pbenchmark.label=before` (and `-Pbenchmark.only` to keep
    it short).
2. Make the change, and run the same command with `-Pbenchmark.label=after`.
3. Compare the two files row by row. A difference smaller than the run-to-run spread (see below) isn't one: run again,
    or raise `-Pbenchmark.runs`.

## Reading the numbers

- They are relative, not a phone's: compare rows **within one run**, or a before and an after taken back to back.
- Judge by **p95** for frames, and by the worst frame for a page opening. Cold numbers are one sample each, and the
    first items of a pass pay the most JIT: the first page `PageBenchmark` opens (Achievements) also pays for what every
    page shares, so its cold figure is high whatever its own cost (it opened at ~40ms cold once Rules had gone first).
- Robolectric repaints everything at each capture, so a capture is the whole drawing's cost, not what changed. A whole
    window's capture is mostly the harness: the same frame captured twice costs the same (~36ms for any page), which is
    why `PageBenchmark` judges by composition and layout. What a frame actually re-records needs the emulator (below).
- A full-catalogue run is noisy: a row's p95 can swing by a few ms between runs. The `_blank` rows show the harness's own
    floor.
- Robolectric doesn't model the GPU. Real drawing cost needs a device (HWUI bars, `adb shell dumpsys gfxinfo <package>`),
    and so do release-build numbers. The sandbox emulator's timings mean nothing as absolutes.

Record what a change moved, and any new standing costs, in `.claude/BENCHMARKS.md` ("Current costs"), with the date
and the report it came from.

## Adding a set-up

A new kind of art or a new page gets its benchmark here, not a throwaway file.

- Extend `Benchmark` (`BenchmarkSupport.kt`), name the class `*Benchmark`, and wrap the test in `benchmark { }`: the
    clock is the test's (`autoAdvance` off) and the timeout an hour.
- Time with `frame()` / `frames(n)` (compose and layout, then a capture; pass `{ onNodeWithTag(...) }` to capture only
    the art, as a whole-window capture adds a ~9ms floor that buries small differences). Change state with `change { }`.
    Move time without drawing with `idle(ms)` and `idleUntil(what) { ... }`.
- Loop `for (pass in passes)` outside the items, skip recording on pass 0 (the warm-up), and filter items with
    `wanted(id, name)`. Collect into `Figures` and write one `Report` per test.
- Add a row to the table above.

Set-ups that aren't in the suite yet:

- **Whole game screen.** Build `gameViewModel()` (`commonTest/.../UiTestSupport.kt`), call `startGame { "Player $it" }`,
    then show `GameScreen(viewModel, onBackToMenu = {})` inside `LocalPlatformServices provides SilentPlatformServices`
    and `LudoPlusTheme`. Roll with `onNodeWithContentDescription("Die").performSemanticsAction(SemanticsActions.OnClick)`,
    and move with `viewModel.move(...)`.
- **A Styles category page with every style shown.** `StyleCategoryScreen(stylesViewModel(), category, ...)` with every
    achievement unlocked (`AchievementsState(unlockedAt = Achievement.entries.associateWith { 1L })`);
    `StyleCategoryPageTest` sets one up.
- **A stress catalog** (to see how a page scales before the art exists). Repeat each `StyleFamily` N times in
    `StyleCatalog`'s constructor, each copy renamed ("Marble 2") with a delegating style of its own id
    (`class Copied(override val id: String, base: DiceStyle) : DiceStyle by base`). Copies share cached surfaces, so
    they understate first-time cost. This one stays a local edit: set N back to 1 and never commit it.

## Finding where the time goes

Temporary instrumentation, added to a benchmark while investigating and taken out after:

- **Sampling profiler.** A daemon thread reads `mainThread.stackTrace` every 0.2ms around the frames of interest.
    Count the innermost `net.zodac` frame (app code), or every frame on the stack (which Compose phase:
    `performRecompose`, `measureAndLayout`, `applyChanges`, `layoutText`...). Samples with no `net.zodac` frame are
    Compose's own work; text layout hides under classes named `Text`/`Paragraph`. Keep the state in top-level
    `@Volatile` vars.
- **Which text re-lays out.** Add `onTextLayout = { println("TL file:line " + it.layoutInput.text) }` temporarily.
    The callbacks for a frame arrive after it.
- **Which composables recompose.** Bump a counter (a `var` on an `object`) at the top of each composable and print it
    per frame.
- **Recording vs replaying.** Capture the same frame twice. If the second capture is as slow as the first, the time
    is the harness's, not the app's.
- **What a state change re-records.** Robolectric can't show this, as it repaints everything each capture. Use the
    emulator, which has real RenderNodes: a throwaway Activity in a temporary `app/android/src/debug` (its own manifest
    entry, exported), showing the scene and logging percentiles of `FrameMetrics.DRAW_DURATION` from
    `window.addOnFrameMetricsAvailableListener`. Launch it with `adb shell am start -n`. Compare within a run, ignore
    the first launch after an install, and delete the source set afterwards.
