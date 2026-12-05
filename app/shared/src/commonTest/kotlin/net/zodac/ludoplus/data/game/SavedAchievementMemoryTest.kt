package net.zodac.ludoplus.data.game

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.zodac.ludoplus.game.AchievementMemory
import net.zodac.ludoplus.game.AchievementTracker
import net.zodac.ludoplus.game.GameFeats
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.game.PawnRef
import net.zodac.ludoplus.game.PortalPassage
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.model.Achievement
import net.zodac.ludoplus.model.AchievementCounter
import net.zodac.ludoplus.model.Difficulty
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.model.PowerUp

/** What an achievement tracker kept, saved with its game ([SavedGameJson]): a game continued from its save earns as one never stopped. */
class SavedAchievementMemoryTest {

    private val players = listOf(PlayerConfig(1, PlayerType.HUMAN, "Me")) + (2..4).map { PlayerConfig(it, PlayerType.AI, "P$it", Difficulty.HARD) }

    private fun started(state: GameState, mode: GameMode, memory: AchievementMemory?) = StartedGame(
        mode = mode,
        players = players,
        state = state,
        finishMillis = (state.finishingOrder + state.knockedOut).distinct().associateWith { 0L },
        id = "0123456789abcdef0123456789abcdef",
        achievements = memory,
    )

    /** [memory] through a save of a game at [state] and back. */
    private fun throughSave(state: GameState, mode: GameMode, memory: AchievementMemory): AchievementMemory? =
        SavedGameJson.decode(SavedGameJson.encode(started(state, mode, memory))).achievements

    /** What a game's steps have earned, as the store keeps it: each achievement once, and the counts added up. */
    private class Earned {
        val achievements = mutableSetOf<Achievement>()
        val counts = mutableMapOf<AchievementCounter, Int>()

        /** Takes in [feats]: the achievements new to the store, which are all it announces. */
        fun add(feats: GameFeats): Set<Achievement> {
            for ((counter, count) in feats.counts) counts[counter] = (counts[counter] ?: 0) + count
            return (feats.achievements - achievements).also { achievements += it }
        }
    }

    @Test
    fun `a game saved and continued after every step earns as one never stopped - in every mode`() {
        for (mode in GameMode.entries) {
            repeat(GAMES) { game ->
                val random = Random(game)
                var state = GameState.new(mode, players.size, rules = mode.rules.forPlayers(players.size), seed = game.toLong())
                val straight = AchievementTracker(players)
                val straightEarned = Earned()
                val continuedEarned = Earned()
                var memory = AchievementMemory()
                var steps = 0
                while (!state.isFinished && steps < MAX_STEPS) {
                    val next = when (val phase = state.phase) {
                        TurnPhase.AwaitingRoll -> LudoEngine.roll(state, random)
                        is TurnPhase.AwaitingMove -> LudoEngine.move(state, phase.moves.random(random))
                        TurnPhase.Finished -> state
                    }
                    val step = "$mode, game $game, step $steps"
                    val continued = AchievementTracker(players, memory = memory)
                    val straightFeats = straight.observe(state, next)
                    val continuedFeats = continued.observe(state, next)
                    assertEquals(straightEarned.add(straightFeats), continuedEarned.add(continuedFeats), step)
                    assertEquals(straightFeats.streak to straightFeats.levels, continuedFeats.streak to continuedFeats.levels, step)
                    // Left, as the game screen leaves it: what's waiting to be counted is, before the save.
                    continuedEarned.add(continued.flush())
                    memory = checkNotNull(throughSave(next, mode, continued.memory())) { "$step: not read back" }
                    assertEquals(straight.memory(), memory, step)
                    state = next
                    steps++
                }
                straightEarned.add(straight.flush())
                assertEquals(straightEarned.counts, continuedEarned.counts, "$mode, game $game")
            }
        }
    }

    @Test
    fun `every part of what a tracker kept comes back from its save`() {
        val memory = AchievementMemory(
            turnCaptures = 1,
            turnHomes = 2,
            theirTurnCaptures = 1,
            capturesOf = mapOf(1 to 2, 3 to 1),
            capturedPawns = setOf(PawnRef(1, 0), PawnRef(3, 2)),
            timesEachCaptured = mapOf(0 to 2),
            payback = 2 to 9,
            lapPawn = 3,
            leftYardOnTurn = mapOf(0 to 4, 3 to 7),
            nearMisses = 2,
            rollsWithoutSix = 4,
            onesInARow = 1,
            lastRoll = 1,
            sameInARow = 2,
            recentRolls = listOf(1, 2, 3),
            seenFromStart = true,
            everBehind = true,
            trailedBadly = true,
            ledBadly = true,
            firstHome = 2,
            lastOut = true,
            capturedBy = setOf(1, 2),
            oneByOne = false,
            rollCaptures = 1,
            portalsTaken = mapOf(1 to setOf(PortalPassage(seat = 2, long = true, onwards = false), PortalPassage(seat = 0, long = false, onwards = true))),
            powerUpsTaken = setOf(PowerUp.DOUBLE),
            hadAllOnBoard = true,
        )
        assertEquals(memory, throughSave(GameState.new(GameMode.CLASSIC, players.size), GameMode.CLASSIC, memory))
        val fresh = AchievementMemory()
        assertEquals(fresh, throughSave(GameState.new(GameMode.CLASSIC, players.size), GameMode.CLASSIC, fresh))
        // Only what isn't as a game starts is written.
        assertTrue("\"achievements\":{}" in SavedGameJson.encode(started(GameState.new(GameMode.CLASSIC, players.size), GameMode.CLASSIC, fresh)))
        val early = SavedGameJson.encode(started(GameState.new(GameMode.CLASSIC, players.size), GameMode.CLASSIC, AchievementMemory(seenFromStart = true, rollsWithoutSix = 1, lastRoll = 3, sameInARow = 1, recentRolls = listOf(3))))
        assertTrue("\"achievements\":{\"rollsWithoutSix\":1,\"lastRoll\":3,\"sameInARow\":1,\"recentRolls\":[3],\"seenFromStart\":true}" in early, early)
    }

    @Test
    fun `a game saved without it - or with one that can't be read - is continued without it - and a power-up no longer known is passed over`() {
        val state = GameState.new(GameMode.CLASSIC, players.size)
        val json = SavedGameJson.encode(started(state, GameMode.CLASSIC, AchievementMemory(seenFromStart = true, powerUpsTaken = setOf(PowerUp.DOUBLE))))
        assertNull(SavedGameJson.decode(SavedGameJson.encode(started(state, GameMode.CLASSIC, null))).achievements)
        val damaged = SavedGameJson.decode(json.replace("\"seenFromStart\":true", "\"seenFromStart\":3"))
        assertNull(damaged.achievements)
        assertEquals(state, damaged.state)
        val retired = SavedGameJson.decode(json.replace("\"${PowerUp.DOUBLE.id}\"", "\"no_such_power_up\"")).achievements
        assertEquals(AchievementMemory(seenFromStart = true), retired)
        assertTrue("achievements" !in SavedGameJson.encode(started(state, GameMode.CLASSIC, null)))
    }

    private companion object {
        const val GAMES = 3

        /** Enough for any game to be well under way, and to end most. */
        const val MAX_STEPS = 3_000
    }
}
