---
name: test
description: Run this project's tests, lint and build gates (all or one class), read the failures, and avoid the known test traps. Use when verifying any change.
---

# Running the tests and gates

Run from `/work`. Compiler and lint warnings fail the build (`allWarningsAsErrors`, lint `warningsAsErrors`), but
Gradle's own warnings (deprecations, the manifest merger, plugins) don't, and `-q` hides them. Chain with `&&` so a
failure stops what follows.

## The full gate (before a commit)

```sh
./gradlew testDebugUnitTest :app:shared:lint lintDebug lintRelease assembleDebug :app:android:assembleRelease \
  :app:baselineprofile:compileNonMinifiedReleaseKotlin --console=plain 2>&1 | grep -v -E '^> Task|^$'
```

- `:app:baselineprofile:compileNonMinifiedReleaseKotlin` compiles the Baseline Profile journey, as CI's lint job does:
    nothing else builds it before a release's emulator job.
- The root `testDebugUnitTest` runs both modules' test suites: `:app:shared`'s as Android runs them (`commonTest`
    and `androidHostTest`), and `:app:android`'s.
- `app/android` has two flavours, `play` and `github` (`.claude/DESIGN.md`, "Distribution"). Its `testDebugUnitTest`
    and `lintDebug` run both (`testPlayDebugUnitTest`, `testGithubDebugUnitTest`, ...), so `src/test` runs twice, once
    in each app, with `src/testPlay` and `src/testGithub` once in their own.
- `lintRelease` is both release builds' full lint (`lintPlayRelease`, `lintGithubRelease`): the release-only source
    sets and manifests, which `lintDebug` never sees.
- `:app:android:assembleRelease` is the release job's build for both apps: R8, and the release lint
    (`lintVitalPlayRelease`, `lintVitalGithubRelease`), which `lintDebug` doesn't run. Without the signing secrets it
    builds unsigned, which is fine here.
- No `-q`, so Gradle's warnings show. Read what's left after the task lines. Known and left (third-party, already
    on their newest versions): AGP's `Configuration.setVisible` deprecation, and the AboutLibraries plugin's
    "resolved during configuration time" lines. Also left, by the maintainer's choice: the manifest merger's two "tagged
    ... to remove other declarations but no other declaration present" warnings (INTERNET, ACCESS_NETWORK_STATE) from
    `mergePlayDebugUnitTestManifest`. The unit-test merge has no Billing library manifest to remove them from; the app
    builds are clean. Anything else is new: fix it.

After changing a workflow, a shell script (`*.sh`, `.githooks/`), a Dockerfile, or a Markdown file (`RELEASE_NOTES.md`
aside), also run its linter (CI's `lint.yml` runs all four). Each runs from a pinned Docker image, with its rules from
the `code-quality-config` submodule:

```sh
.github/scripts/lint_workflows.sh && .github/scripts/lint_shell_scripts.sh && .github/scripts/lint_dockerfiles.sh && .github/scripts/lint_markdown.sh
```

## While iterating

| What                                                                                         | Command                                                                                 |
|----------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------|
| One shared test as Android runs it (`commonTest`, `androidHostTest`; Robolectric for the UI) | `./gradlew -q :app:shared:testAndroidHostTest --tests '*BoardSemanticsTest'`            |
| One app test (`app/android/src/test`, or `src/testPlay`)                                     | `./gradlew -q :app:android:testPlayDebugUnitTest --tests '*MainActivitySmokeTest'`      |
| One in the github app (`src/testGithub`, or `src/test` as the github app runs it)            | `./gradlew -q :app:android:testGithubDebugUnitTest --tests '*GithubFlavourTest'`        |
| One test method                                                                              | `--tests '*BoardSemanticsTest.a score box*'`                                            |
| Lint per module                                                                              | `./gradlew -q :app:shared:lint :app:android:lintPlayDebug :app:android:lintGithubDebug` |

Failures and `println` output are in `app/android/build/test-results/test{Play,Github}DebugUnitTest/TEST-*.xml` and
`app/shared/build/test-results/testAndroidHostTest/TEST-*.xml`. Grep for `<failure`; output is under `system-out`.
Add `--rerun` to re-run a test Gradle thinks is up to date. Otherwise it serves the old result - from the build cache too
(`FROM-CACHE`), even for source you put back as it was - and a scratch render keeps the old PNG, so check its timestamp.
Always `--rerun` when proving a guard can fail.

`:app:android`'s classes run in two JVMs (`maxParallelForks` in `app/android/build.gradle.kts`), so a test can't count
on the classes before it in the same JVM; nor can a shared one on what another class left behind. The configuration
cache is on (`gradle.properties`).

## Where tests live

The tiers, and why a test isn't in the one above it, are in `.claude/MULTIPLATFORM.md`, "Tests". In short:

- **`app/shared/src/commonTest`**, platform-neutral like `commonMain`, is the default: logic, view models, and UI. A UI
    test extends `UiTest`, runs each test in `uiTest { }` (`uiTest(TestScreen(360, 800))` for a screen size) and drives
    `compose` as an Android test's rule. Robolectric draws it (SDK 36, native graphics, `robolectric.properties`), and
    `Res` resolves.
- **`app/shared/src/androidHostTest`**: a shared test that needs Android - another language (`@Config`), an Android
    API (`ShadowLooper`, `Bitmap`, `android.icu`), or something a desktop target's test harness couldn't do, should one
    be added back (`MULTIPLATFORM.md`, "Tests"); it says which. And the checks that read the source tree from disk (the
    i18n guards, `CommonCodeIsPlatformNeutralTest`).
- **`app/android/src/test`**: the app itself - `MainActivity`, `device/`, the manifest, Room on Android's SQLite, the
    store-asset generators. What only one app has goes in `src/testPlay` (Play Games, Sidekick, the Play Console sheets)
    or `src/testGithub` (progress files on Android).
- **`RelayNetplayTest`** (`src/testPlay`) needs the Firebase emulator, and is skipped without it, so the gate never runs
    it: `.github/scripts/test_relay.sh` does (node, npm, and the internet the first time). Run it after any change to
    `netplay/RelayNetplay.kt` or `firebase/database.rules.json`; the rules' own tests are
    `.github/scripts/test_database_rules.sh`.

## Traps

- **A screen test** (`GameScreen`) needs `LocalPlatformServices provides SilentPlatformServices`; `TutorialScreenTest`
    and `MoveLogRoomTest` are the pattern.
- **View-model tests** set `Dispatchers.setMain(StandardTestDispatcher())` and `runTest` on that dispatcher. Use
    `advanceTimeBy` + `runCurrent` for timers, and `setPacing(GamePacing(...))` to skip animation waits. In a timed
    game, `advanceUntilIdle` plays every turn out through timeouts.
- **Pin what's real.** `GameViewModel` defaults to `Random.Default`, the real clock and the phone's hour: pass a seeded
    `Random`, `elapsedMillis`/`now`, and `localHour` (Midnight Run unlocks from midnight to 6am), so no result depends
    on when it runs. `gameViewModel()` (`UiTestSupport.kt`) passes none of them.
- **Only do what the UI allows.** The engine throws on impossible actions.
- **Pick rolls that tell the rules apart.** Drive the engine with `LudoEngine.applyRoll`/`applyDice` (or a seed found
    by search, as `GameViewModelTest.noSixFirst`), and work out the expected values by hand before asserting.
- **Process-wide memories.** A screen that remembers its place for the process has a reset; call it before opening
    that screen (`resetAchievementsScrollMemory`, `resetRulesPageMemory`, `resetLeaderboardWarmUpForTest`).
- **Fakes.** `InMemoryPreferences`, `InMemoryGameResultDao`, `InMemoryAchievementStore`, and `InMemoryRelay` (commonTest) are the shared ones,
    with `UiTestSupport.kt`'s view models and `inMemoryAppContainer()`; reuse them rather than writing another.
    `:app:android` can't see them.
- **Prove a guard can fail.** Remove the fix, watch the test fail, then put it back. Do this one guard at a time.
- **Cached formatters leak between tests in one JVM.** Run a locale test on its own when checking that it can fail.
- **`waitForIdle()`, never `awaitIdle()`.** Since Compose 1.13, `awaitIdle()` can hang forever: it idles inside an
    unconfined event loop, where a `stringResource` not yet cached queues its load on that same thread and then parks it.
    The test never ends, and the gate hangs on it.
- **Drags in a test stop before they lift.** One `moveBy` then `up()` reads as a fling to Compose 1.13's velocity
    tracker; add `moveBy(Offset.Zero, delayMillis = 150)` first, as `ScrollbarDragTest` does.
- **Semantics-cleared text can't be found.** Use `useUnmergedTree = true`, or say in the report that it is untested.
- Canvas drawing only runs in native graphics mode, which is already the default here.
