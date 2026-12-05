package net.zodac.ludoplus.game

import net.zodac.ludoplus.model.PowerUp

/**
 * What an [AchievementTracker] has kept of one game so far that an achievement still to come may need, and that the game's
 * [GameState] can't show. Saved with the game ([StartedGame.achievements]), so a game continued from its save is watched
 * as if it had never stopped. Each field is the tracker's own of the same name.
 *
 * Not in it: what the game has earned already (the store never unlocks one twice), and its counts not yet handed over
 * (leaving the game hands them over).
 */
data class AchievementMemory(
    val turnCaptures: Int = 0,
    val turnHomes: Int = 0,
    val theirTurnCaptures: Int = 0,
    val capturesOf: Map<Int, Int> = emptyMap(),
    val capturedPawns: Set<PawnRef> = emptySet(),
    val timesEachCaptured: Map<Int, Int> = emptyMap(),
    /** Who last captured one of player 1's pawns, and the turn of player 1's after it. */
    val payback: Pair<Int, Int>? = null,
    val lapPawn: Int? = null,
    val leftYardOnTurn: Map<Int, Int> = emptyMap(),
    val nearMisses: Int = 0,
    val rollsWithoutSix: Int = 0,
    val onesInARow: Int = 0,
    val lastRoll: Int = 0,
    val sameInARow: Int = 0,
    val recentRolls: List<Int> = emptyList(),
    val seenFromStart: Boolean = false,
    val everBehind: Boolean = false,
    val trailedBadly: Boolean = false,
    val ledBadly: Boolean = false,
    val firstHome: Int? = null,
    val lastOut: Boolean = false,
    val capturedBy: Set<Int> = emptySet(),
    val oneByOne: Boolean = true,
    val rollCaptures: Int = 0,
    val portalsTaken: Map<Int, Set<PortalPassage>> = emptyMap(),
    val powerUpsTaken: Set<PowerUp> = emptySet(),
    val hadAllOnBoard: Boolean = false,
)

/** A pair of portals one of player 1's pawns went through: the pair by its name ([seat], and whether it's [long]), and whether it went [onwards]. */
data class PortalPassage(val seat: Int, val long: Boolean, val onwards: Boolean)
