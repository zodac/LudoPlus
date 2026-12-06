package net.zodac.ludoplus.benchmark

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import net.zodac.ludoplus.data.InMemoryPreferences
import net.zodac.ludoplus.data.game.InProgressGameRepository
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlin.test.Test
import net.zodac.ludoplus.inMemoryAppContainer
import net.zodac.ludoplus.ui.LudoPlusApp
import net.zodac.ludoplus.ui.common.SilentPlatformServices

/** How many frames after its tap a page's opening is timed: past the page cover's fade. */
private const val OPENING_FRAMES = 45

/** How many times a settled window is captured again, unchanged. */
private const val REPLAYS = 5

/** How long the menu is left before a page is opened: its warm-ups (the Styles pages', the Leaderboard's) run meanwhile. */
private const val MENU_MILLIS = 3_000L

/** A page and how it's opened from the menu: tapping [path]'s texts in turn, the last one timed, with a game saved to continue where [saved]. */
private class Page(val name: String, vararg val path: String, val saved: Boolean = false)

private val PAGES = listOf(
    Page("Achievements", "Achievements"),
    Page("Leaderboard", "Leaderboard"),
    Page("Statistics", "Statistics"),
    Page("Styles", "Styles"),
    Page("Rules", "Rules"),
    Page("Settings", "Settings"),
    Page("New Game", "Play"),
    Page("Game", "Play", "Start Game"),
    Page("Continue", "Continue", saved = true),
)

/**
 * Opening each page from the menu, in the whole app (in-memory data, nothing unlocked): every frame from the tap until the
 * page cover has gone, whole-window captures; Continue from a menu with a game saved. Each opening is from a freshly started app on a menu left [MENU_MILLIS], so
 * the warm-up pass is each page's first opening in the process (cold) and the runs are later ones (warm).
 */
class PageBenchmark : Benchmark() {

    @Test
    fun pages() = benchmark {
        var launch by mutableIntStateOf(0)
        var saving by mutableStateOf(false)
        setContent {
            key(launch) {
                if (launch > 0) LudoPlusApp(container = inMemoryAppContainer(saved = savedGame(saving)), platform = SilentPlatformServices) else Box(Modifier.fillMaxSize())
            }
        }
        // An empty window: the floor every capture below costs.
        frames(10)
        val floor = List(REPLAYS) { replay() }.median()
        val figures = Figures()
        for (pass in passes) for (page in PAGES.filter { wanted(it.name) }) {
            change {
                saving = page.saved
                launch++
            }
            idleUntil("the menu") { exists("Rules") }
            idle(MENU_MILLIS)
            for (step in page.path.dropLast(1)) {
                tap(step)
                idleUntil("$step's page") { exists(page.path.last()) }
                idle(MENU_MILLIS)
            }
            tap(page.path.last())
            val opening = frames(OPENING_FRAMES)
            // The settled page drawn again with nothing changed: what the harness's software replay of the window costs.
            val replay = List(REPLAYS) { replay() }.median()
            val column = if (pass == 0) "cold" else "warm"
            figures.add(page.name, "$column compose", opening.maxOf(Frame::compose))
            figures.add(page.name, "$column 10 composes", opening.take(10).sumOf(Frame::compose))
            if (pass == 0) continue
            figures.add(page.name, "draw max", opening.maxOf(Frame::draw))
            figures.add(page.name, "replay", replay)
        }
        val report = Report(
            "PageBenchmark",
            "Each page's opening from the menu, $OPENING_FRAMES frames from the tap. Compose: its worst frame's composition and layout, and its first 10 " +
                "frames' together - the figure to judge by. Draw max: its worst whole-window capture, against replay, the settled page captured again " +
                "unchanged: Robolectric replays the whole window in software at each capture, so a draw near its replay is the harness, not the page. " +
                "Cold: the first opening in the process (one sample). Warm: later openings. An empty window's capture is %.1f.".format(floor),
        )
        figures.table(
            report,
            "page",
            listOf("cold compose", "cold 10 composes", "warm compose", "warm 10 composes", "draw max", "replay"),
            sortBy = "warm compose",
        )
        report.write(runs)
    }

    /** A saved game's store: with a four-player Classic game a few turns in to continue where [withGame], or none. */
    private fun savedGame(withGame: Boolean) = InProgressGameRepository(InMemoryPreferences()).also { repository ->
        if (!withGame) return@also
        var state = GameState.new(GameMode.CLASSIC, 4)
        state = LudoEngine.applyRoll(LudoEngine.move(LudoEngine.applyRoll(state, 6), 0), 3)
        val players = (1..4).map { PlayerConfig(slot = it, type = PlayerType.HUMAN, name = "Player $it") }
        repository.save(StartedGame(GameMode.CLASSIC, players, state, id = "0".repeat(32)))
    }

    /** Captures the window again without moving the clock, in ms. */
    private fun ComposeUiTest.replay(): Double {
        val start = System.nanoTime()
        onRoot().captureToImage()
        return (System.nanoTime() - start) / 1e6
    }

    private fun ComposeUiTest.exists(text: String) = onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.tap(text: String) {
        val node = onAllNodes(hasText(text))[0]
        // Not every page's button is in a scrolling column.
        try {
            node.performScrollTo()
        } catch (_: AssertionError) {
            // Already in view.
        }
        node.performClick()
    }
}
