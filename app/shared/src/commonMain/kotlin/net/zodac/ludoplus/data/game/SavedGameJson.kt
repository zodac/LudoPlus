package net.zodac.ludoplus.data.game

import net.zodac.ludoplus.data.JsonArray
import net.zodac.ludoplus.data.JsonNumber
import net.zodac.ludoplus.data.JsonObject
import net.zodac.ludoplus.data.JsonParseException
import net.zodac.ludoplus.data.JsonString
import net.zodac.ludoplus.data.array
import net.zodac.ludoplus.data.boolean
import net.zodac.ludoplus.data.buildJsonObject
import net.zodac.ludoplus.data.flag
import net.zodac.ludoplus.data.int
import net.zodac.ludoplus.data.intOrNull
import net.zodac.ludoplus.data.ints
import net.zodac.ludoplus.data.jsonInts
import net.zodac.ludoplus.data.long
import net.zodac.ludoplus.data.longs
import net.zodac.ludoplus.data.obj
import net.zodac.ludoplus.data.objOrNull
import net.zodac.ludoplus.data.objectList
import net.zodac.ludoplus.data.parseJson
import net.zodac.ludoplus.data.string
import net.zodac.ludoplus.data.stringOrNull
import net.zodac.ludoplus.data.stringList
import net.zodac.ludoplus.data.toJson
import net.zodac.ludoplus.game.AchievementMemory
import net.zodac.ludoplus.game.Cataclysm
import net.zodac.ludoplus.game.GameEvent
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.GhostMove
import net.zodac.ludoplus.game.Ghosts
import net.zodac.ludoplus.game.LogEntry
import net.zodac.ludoplus.game.MoveLog
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.game.Move
import net.zodac.ludoplus.game.PawnRef
import net.zodac.ludoplus.game.PortalPassage
import net.zodac.ludoplus.game.PlayerState
import net.zodac.ludoplus.game.Portals
import net.zodac.ludoplus.game.PowerUpEffect
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.model.BoardGeometry
import net.zodac.ludoplus.model.Difficulty
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.model.GameRules
import net.zodac.ludoplus.model.HouseRule
import net.zodac.ludoplus.model.PawnPosition
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.model.Portal
import net.zodac.ludoplus.model.PowerUp
import net.zodac.ludoplus.model.StoredId
import net.zodac.ludoplus.model.canHavePortal
import net.zodac.ludoplus.model.portals
import net.zodac.ludoplus.model.storedIdOf
import net.zodac.ludoplus.model.withHouseRules
import net.zodac.ludoplus.game.StartedGame

/**
 * The saved form of a game in progress ([StartedGame]), as JSON. Hand-written over the app's own [JsonObject] tree.
 *
 * The rules aren't written whole: a game follows its mode's ([GameMode.rules]), changed by what is written: the house
 * rules on, by id ([GameRules.houseRules], from [VERSION] 2), the pawns each where a house rule says, the teams, and [GameRules.stopAtFirstWinner] when on. A
 * roll waiting for a move is written as the roll alone; its moves are worked out again.
 * Anything that doesn't make a playable game fails [decode] with an [IllegalArgumentException] (a [JsonParseException]
 * for JSON that can't be read). Its move log ([StartedGame.log]) isn't needed to play: one that can't be read is dropped, and so
 * is what the achievement tracker kept ([StartedGame.achievements]), the game then watched from there on alone.
 */
object SavedGameJson {
    /** The format written. One from a newer app, with a higher version, isn't read. */
    const val VERSION = 2

    /** [game] as JSON, with its move log unless [withLog] is false (a netplay message, kept small). */
    fun encode(game: StartedGame, withLog: Boolean = true): String = buildJsonObject {
        put("version", VERSION)
        put("mode", game.mode.id)
        put("startedAt", game.startedAtEpochMillis)
        put("playMillis", game.playMillis)
        // Each finished player's finish time, keyed by player index.
        put("finishMillis", JsonObject(game.finishMillis.entries.associate { (player, millis) -> player.toString() to JsonNumber(millis) }))
        put("players", JsonArray(game.players.map(::encodePlayer)))
        // Who went first, in the shape of the roll-off that once chose them (with no rounds), which 1.0.1 and older need.
        put("rollOff", buildJsonObject {
            put("rounds", JsonArray(emptyList()))
            put("first", game.first)
        })
        // A custom mode's name, for the game to be shown under; absent for a built-in mode.
        game.customName?.let { put("customName", it) }
        // The game's id, for telling its copies apart from other games' in a merge; absent for a game without one.
        game.id?.let { put("id", it) }
        put("steps", game.steps)
        if (game.state.rules.stopAtFirstWinner) put("stopAtFirstWinner", true)
        // The house rules on, in their own order; absent for none.
        if (game.state.rules.houseRules.isNotEmpty()) put("houseRules", JsonArray(HouseRule.entries.filter { it in game.state.rules.houseRules }.map { JsonString(it.id) }))
        if (game.state.rules.pawnsChanged) put("pawns", game.state.rules.pawnsPerPlayer)
        // A team game's teams and their two options; absent for a game without teams.
        game.state.rules.teams?.let { teams ->
            put("teams", jsonInts(teams))
            put("partnerCaptures", game.state.rules.partnerCaptures)
            put("rollForPartners", game.state.rules.rollForPartners)
        }
        put("state", encodeState(game.state))
        // Every move so far, first first; absent for none, and in a netplay message.
        if (withLog && game.log.isNotEmpty()) put("log", JsonArray(game.log.map(::encodeLogEntry)))
        // What player 1's achievement tracker had kept; absent where the game has none with it.
        game.achievements?.let { put("achievements", encodeMemory(it)) }
    }.toJson()

    fun decode(json: String): StartedGame {
        val obj = parseJson(json) as? JsonObject ?: throw JsonParseException("Not a JSON object")
        val version = obj.int("version")
        require(version in 1..VERSION) { "Saved game version $version isn't one this app reads" }
        val mode = storedId<GameMode>(obj.string("mode"))
        val players = obj.objectList("players").map(::decodePlayer)
        val first = obj.obj("rollOff").int("first")
        require(first in players.indices) { "No player $first to go first" }
        val teams = if ("teams" in obj) obj.array("teams").ints() else null
        require(teams == null || teams.size == players.size) { "${teams?.size} teams for ${players.size} players" }
        val rules = mode.rules.forPlayers(players.size).copy(
            stopAtFirstWinner = obj.flag("stopAtFirstWinner"),
            teams = teams,
            partnerCaptures = teams != null && obj.boolean("partnerCaptures"),
            rollForPartners = teams == null || obj.boolean("rollForPartners"),
        ).withHouseRules((if ("houseRules" in obj) obj.stringList("houseRules").map { storedId<HouseRule>(it) }.toSet() else emptySet()))
            .withPawns(obj.intOrNull("pawns")?.also { require(it in GameRules.PAWN_CHOICES) { "$it pawns each" } })
        val state = decodeState(obj.obj("state"), mode, rules, players.size)
        val playMillis = obj.long("playMillis")
        require(playMillis >= 0) { "Negative play time" }
        val finishMillis = obj.obj("finishMillis").longs().entries.associate { (player, millis) ->
            val index = player.toIntOrNull()?.takeIf { it in players.indices } ?: throw JsonParseException("No player \"$player\"")
            require((state.isFinished || index in state.knockedOut || state.players[index].isFinished(state.board)) && millis in 0..playMillis) { "Player $index's finish time doesn't fit" }
            index to millis
        }
        require(finishMillis.keys == state.finishingOrder.toSet() + state.knockedOut) { "A finished player has no finish time" }
        return StartedGame(
            mode,
            players,
            state,
            first,
            startedAtEpochMillis = obj.long("startedAt"),
            playMillis = playMillis,
            finishMillis = finishMillis,
            customName = obj.stringOrNull("customName"),
            id = obj.stringOrNull("id"),
            steps = obj.intOrNull("steps")?.also { require(it >= 0) { "Negative steps" } } ?: 0,
            log = runCatching {
                if ("log" in obj) MoveLog.withTurns(obj.objectList("log").map { decodeLogEntry(it, players.size) }, state) else emptyList()
            }.getOrDefault(emptyList()),
            achievements = runCatching { obj.objOrNull("achievements")?.let(::decodeMemory) }.getOrNull(),
        )
    }

    /** [memory] with only what isn't as a game starts: a game early on writes little or nothing. */
    private fun encodeMemory(memory: AchievementMemory): JsonObject = buildJsonObject {
        fun count(key: String, value: Int) {
            if (value != 0) put(key, value)
        }
        fun flag(key: String, value: Boolean, unset: Boolean) {
            if (value != unset) put(key, value)
        }
        fun counts(key: String, value: Map<Int, Int>) {
            if (value.isNotEmpty()) put(key, jsonInts(value.byKey()))
        }
        fun numbers(key: String, value: List<Int>) {
            if (value.isNotEmpty()) put(key, jsonInts(value))
        }
        count("turnCaptures", memory.turnCaptures)
        count("turnHomes", memory.turnHomes)
        count("theirTurnCaptures", memory.theirTurnCaptures)
        counts("capturesOf", memory.capturesOf)
        if (memory.capturedPawns.isNotEmpty()) put("capturedPawns", encodePawns(memory.capturedPawns.toList()))
        counts("timesEachCaptured", memory.timesEachCaptured)
        memory.payback?.let { (capturer, turn) -> put("payback", jsonInts(listOf(capturer, turn))) }
        memory.lapPawn?.let { put("lapPawn", it) }
        counts("leftYardOnTurn", memory.leftYardOnTurn)
        count("nearMisses", memory.nearMisses)
        count("rollsWithoutSix", memory.rollsWithoutSix)
        count("onesInARow", memory.onesInARow)
        count("lastRoll", memory.lastRoll)
        count("sameInARow", memory.sameInARow)
        numbers("recentRolls", memory.recentRolls)
        flag("seenFromStart", memory.seenFromStart, unset = false)
        flag("everBehind", memory.everBehind, unset = false)
        flag("trailedBadly", memory.trailedBadly, unset = false)
        flag("ledBadly", memory.ledBadly, unset = false)
        memory.firstHome?.let { put("firstHome", it) }
        flag("lastOut", memory.lastOut, unset = false)
        numbers("capturedBy", memory.capturedBy.sorted())
        flag("oneByOne", memory.oneByOne, unset = true)
        count("rollCaptures", memory.rollCaptures)
        if (memory.portalsTaken.isNotEmpty()) {
            put("portalsTaken", JsonObject(memory.portalsTaken.entries.sortedBy { it.key }.associate { (pawn, passages) ->
                pawn.toString() to JsonArray(passages.map { buildJsonObject { put("seat", it.seat); put("long", it.long); put("onwards", it.onwards) } })
            }))
        }
        if (memory.powerUpsTaken.isNotEmpty()) put("powerUpsTaken", JsonArray(PowerUp.entries.filter { it in memory.powerUpsTaken }.map { JsonString(it.id) }))
        flag("hadAllOnBoard", memory.hadAllOnBoard, unset = false)
    }

    /** [encodeMemory]'s memory back, each field absent as a game starts: a power-up this app doesn't know is passed over; anything else wrong throws. */
    private fun decodeMemory(obj: JsonObject): AchievementMemory {
        fun int(key: String) = if (key in obj) obj.int(key) else 0
        fun flag(key: String, unset: Boolean) = if (key in obj) obj.boolean(key) else unset
        fun intMap(key: String) = if (key in obj) obj.obj(key).intKeys() else emptyMap()
        fun intList(key: String) = if (key in obj) obj.array(key).ints() else emptyList()
        return AchievementMemory(
            turnCaptures = int("turnCaptures"),
            turnHomes = int("turnHomes"),
            theirTurnCaptures = int("theirTurnCaptures"),
            capturesOf = intMap("capturesOf"),
            capturedPawns = decodePawnsIn(obj, "capturedPawns").toSet(),
            timesEachCaptured = intMap("timesEachCaptured"),
            payback = if ("payback" in obj) obj.array("payback").ints().let { require(it.size == 2) { "Payback isn't a pair" }; it[0] to it[1] } else null,
            lapPawn = if ("lapPawn" in obj) obj.int("lapPawn") else null,
            leftYardOnTurn = intMap("leftYardOnTurn"),
            nearMisses = int("nearMisses"),
            rollsWithoutSix = int("rollsWithoutSix"),
            onesInARow = int("onesInARow"),
            lastRoll = int("lastRoll"),
            sameInARow = int("sameInARow"),
            recentRolls = intList("recentRolls"),
            seenFromStart = flag("seenFromStart", unset = false),
            everBehind = flag("everBehind", unset = false),
            trailedBadly = flag("trailedBadly", unset = false),
            ledBadly = flag("ledBadly", unset = false),
            firstHome = if ("firstHome" in obj) obj.int("firstHome") else null,
            lastOut = flag("lastOut", unset = false),
            capturedBy = intList("capturedBy").toSet(),
            oneByOne = flag("oneByOne", unset = true),
            rollCaptures = int("rollCaptures"),
            portalsTaken = obj.objOrNull("portalsTaken")?.fields.orEmpty().entries.associate { (pawn, passages) ->
                val taken = (passages as? JsonArray ?: throw JsonParseException("A pawn's portals aren't an array")).items.map { item ->
                    val passage = item as? JsonObject ?: throw JsonParseException("A portal passage isn't an object")
                    PortalPassage(passage.int("seat"), passage.boolean("long"), passage.boolean("onwards"))
                }
                (pawn.toIntOrNull() ?: throw JsonParseException("No pawn \"$pawn\"")) to taken.toSet()
            },
            powerUpsTaken = if ("powerUpsTaken" in obj) obj.stringList("powerUpsTaken").mapNotNull { storedIdOf<PowerUp>(it) }.toSet() else emptySet(),
            hadAllOnBoard = flag("hadAllOnBoard", unset = false),
        )
    }

    /** These values keyed by their keys as text, in the keys' order. */
    private fun Map<Int, Int>.byKey(): Map<String, Int> = entries.sortedBy { it.key }.associate { it.key.toString() to it.value }

    /** Every field, each a number, keyed by a number. */
    private fun JsonObject.intKeys(): Map<Int, Int> = ints().mapKeys { it.key.toIntOrNull() ?: throw JsonParseException("Not a number: \"${it.key}\"") }

    /** The format of a log file's lines ([SavedGameLog]). One from a newer app, with a higher version, isn't read. */
    private const val LOG_VERSION = 1

    /** A log file's first line: whose log it is, by the game's [StartedGame.id] ("" for a game with none). */
    fun encodeLogHeader(gameId: String?): String = buildJsonObject {
        put("version", LOG_VERSION)
        put("game", gameId.orEmpty())
    }.toJson()

    /** Whether [header] ([encodeLogHeader]'s) begins [gameId]'s log, in a format this app reads. */
    fun isLogOf(header: String, gameId: String?): Boolean = runCatching {
        val obj = parseJson(header) as JsonObject
        obj.int("version") in 1..LOG_VERSION && obj.string("game") == gameId.orEmpty()
    }.getOrDefault(false)

    /** One entry of a game's move log ([StartedGame.log]) as one line of a log file: JSON, with no line break in it. */
    fun encodeLogLine(entry: LogEntry): String = encodeLogEntry(entry).toJson()

    /** [encodeLogLine]'s entry back, for a game of [playerCount]: throws for a line that can't be read. */
    fun decodeLogLine(line: String, playerCount: Int): LogEntry =
        decodeLogEntry(parseJson(line) as? JsonObject ?: throw JsonParseException("Not a JSON object"), playerCount)

    private fun encodePlayer(player: PlayerConfig): JsonObject = buildJsonObject {
        put("slot", player.slot)
        put("type", player.type.id)
        put("name", player.name)
        put("difficulty", player.difficulty.id)
        put("colour", player.colour.id)
    }

    private fun decodePlayer(obj: JsonObject): PlayerConfig = PlayerConfig(
        slot = obj.int("slot"),
        type = storedId(obj.string("type")),
        name = obj.string("name"),
        difficulty = storedId<Difficulty>(obj.string("difficulty")),
        colour = storedId<PlayerColour>(obj.string("colour")),
    )

    private fun encodeState(state: GameState): JsonObject = buildJsonObject {
        put(
            "players",
            JsonArray(
                state.players.map { player ->
                    buildJsonObject {
                        put("seat", player.seat)
                        put("pawns", jsonInts(player.pawns))
                        put("turns", player.turns)
                        put("captures", player.captures)
                        put("timesCaptured", player.timesCaptured)
                        if (player.capturesOf.isNotEmpty()) put("capturesOf", jsonInts(player.capturesOf.entries.sortedBy { it.key }.associate { it.key.toString() to it.value }))
                        if (player.rolls.isNotEmpty()) put("rolls", jsonInts(player.rolls.entries.sortedBy { it.key }.associate { it.key.toString() to it.value }))
                        // A power-up's, while they last.
                        if (player.doubledRolls > 0) put("doubledRolls", player.doubledRolls)
                        if (player.callUps > 0) put("callUps", player.callUps)
                        if (player.timesHaunted > 0) put("timesHaunted", player.timesHaunted)
                        if (player.shielded.isNotEmpty()) put("shielded", jsonInts(player.shielded.sorted()))
                        if (player.squaresMoved > 0) put("squaresMoved", player.squaresMoved)
                        if (player.powerUpsTaken.isNotEmpty()) put("powerUpsTaken", jsonInts(player.powerUpsTaken.entries.sortedBy { it.key }.associate { it.key.id to it.value }))
                        if (player.portalsTaken > 0) put("portalsTaken", player.portalsTaken)
                        if (player.doubles > 0) put("doubles", player.doubles)
                    }
                },
            ),
        )
        put("current", state.current)
        // The roll waiting for a move, or null while waiting for a roll; a finished game is never saved. With two dice, the
        // dice still to move, and whether the roll has earned another once they are.
        val waiting = state.phase as? TurnPhase.AwaitingMove
        // A pawn waiting to come out free, as the turn starts, has no roll.
        put("roll", waiting?.takeUnless { it.free }?.roll)
        if (waiting?.free == true) put("free", true)
        if (waiting != null && state.rules.dice > 1) {
            put("dice", jsonInts(waiting.dice))
            put("rolled", jsonInts(waiting.rolled))
        }
        if (waiting != null && (state.rules.dice > 1 || waiting.swapping) && waiting.earned) put("earned", true)
        // Landed on a Swap by the last event's move, and whose to swap with yet to pick.
        if (waiting?.swapping == true) put("swapping", true)
        put("rollAgainRun", state.rollAgainRun)
        if (state.rollingAgain) put("rollingAgain", true)
        if (state.yardTriesUsed > 0) put("yardTriesUsed", state.yardTriesUsed)
        put("finishingOrder", jsonInts(state.finishingOrder))
        // Sudden death's count of rounds, and the players with no pawn left; absent where the rules have neither.
        if (state.rules.suddenDeath) put("roundsPlayed", state.roundsPlayed)
        // The turns since sudden death's second stage, the squares the Cataclysm has taken, and those it has just taken (for an online guest to see them go).
        if (state.lostSquares.isNotEmpty()) put("lostSquares", jsonInts(state.lostSquares.sorted()))
        if (state.justLost.isNotEmpty()) put("justLost", jsonInts(state.justLost))
        if (state.suddenDeathTurns > 0) put("suddenDeathTurns", state.suddenDeathTurns)
        // The round sudden death came in: absent before it has, or where a game saved before it was kept.
        state.overtimeRound?.let { put("overtimeRound", it) }
        if (state.knockedOut.isNotEmpty()) put("knockedOut", jsonInts(state.knockedOut))
        // Over: never saved, but an online host sends its guests the game's end (`.claude/NETPLAY.md`).
        if (state.isFinished) put("finished", true)
        // The portals open, each pair by its name and its first square; absent where the rules have none.
        if (state.rules.portals) {
            put("portals", JsonArray(state.portals.map { buildJsonObject { put("seat", it.seat); put("long", it.long); put("first", it.first) } }))
            put("portalOpenings", state.portalOpenings)
        }
        // The power-ups on the board, the turns until the next, and what their chances are drawn from; absent where the rules have none.
        if (state.rules.powerUps) {
            put("powerUps", JsonArray(state.powerUps.map { (square, powerUp) -> buildJsonObject { put("square", square); put("kind", powerUp.id) } }))
            put("turnsToPowerUp", state.turnsToPowerUp)
        }
        // The squares claimed, as (square, player) pairs.
        if (state.claimed.isNotEmpty()) put("claimed", JsonArray(state.claimed.entries.sortedBy { it.key }.map { (square, player) -> jsonInts(listOf(square, player)) }))
        // The ghosts, and the push and move they have just made, for an online guest to see them made.
        if (state.rules.ghosts) {
            put("ghosts", jsonInts(state.ghosts))
            put("turnsSinceGhost", state.turnsSinceGhost)
            state.ghostPush?.let { put("ghostPush", encodeGhostMove(it)) }
            state.ghostMove?.let { put("ghostMove", encodeGhostMove(it)) }
        }
        // Each player's turns as the first pawn came out, which their turns towards a pawn out free count from.
        state.pityFrom?.let { put("pityFrom", jsonInts(it)) }
        if (state.rules.hasChances) put("seed", state.seed.toString())
        state.lastEvent?.let { put("lastEvent", encodeEvent(it)) }
    }

    /**
     * The portals open in [obj], one or more of [board]'s pairs ([portals]), each once, where it opens: anywhere a portal may
     * be, no two sharing a square. All the board's own where [obj] has none.
     */
    private fun decodePortals(obj: JsonObject, board: BoardGeometry): List<Portal> {
        if ("portals" !in obj) return board.portals
        val open = obj.objectList("portals").map { item ->
            val first = item.int("first")
            val pair = requireNotNull(board.portals.firstOrNull { it.seat == item.int("seat") && it.long == item.flag("long") }) { "No such pair of portals" }
            require(first in 0..<board.trackLength) { "A portal is off the track" }
            pair.openAt(board, first)
        }
        require(open.isNotEmpty() && board.portals.all { pair -> open.count(pair::isPair) <= 1 }) { "The portals aren't the board's pairs" }
        val ends = open.flatMap { listOf(it.first, it.second) }
        require(ends.distinct().size == ends.size && ends.all(board::canHavePortal)) { "A portal is where one can't be" }
        return open
    }

    private fun decodeState(obj: JsonObject, mode: GameMode, rules: GameRules, playerCount: Int): GameState {
        val board = rules.board
        val players = obj.objectList("players").map { player ->
            PlayerState(
                seat = player.int("seat"),
                pawns = player.array("pawns").ints(),
                turns = player.int("turns"),
                captures = player.int("captures"),
                timesCaptured = player.int("timesCaptured"),
                capturesOf = if ("capturesOf" in player) player.obj("capturesOf").ints().mapKeys { requireNotNull(it.key.toIntOrNull()) { "No player ${it.key}" } } else emptyMap(),
                rolls = if ("rolls" in player) player.obj("rolls").ints().mapKeys { requireNotNull(it.key.toIntOrNull()) { "No face ${it.key}" } } else emptyMap(),
                doubledRolls = player.intOrNull("doubledRolls") ?: 0,
                callUps = player.intOrNull("callUps") ?: 0,
                timesHaunted = player.intOrNull("timesHaunted") ?: 0,
                shielded = if ("shielded" in player) player.array("shielded").ints().toSet() else emptySet(),
                squaresMoved = player.intOrNull("squaresMoved") ?: 0,
                powerUpsTaken = if ("powerUpsTaken" in player) player.obj("powerUpsTaken").ints().mapKeys { storedId<PowerUp>(it.key) } else emptyMap(),
                portalsTaken = player.intOrNull("portalsTaken") ?: 0,
                doubles = player.intOrNull("doubles") ?: 0,
            )
        }
        require(players.size == playerCount) { "${players.size} players' states for $playerCount players" }
        require(players.map { it.seat }.let { seats -> seats.zipWithNext().all { (a, b) -> a < b } && seats.all { it in 0..<board.seats } }) {
            "The players aren't seated clockwise round the board"
        }
        players.forEach { player ->
            require(player.pawns.size == rules.pawnsPerPlayer) { "A player has ${player.pawns.size} pawns" }
            require(player.pawns.all { if (rules.lastStanding) it == PawnPosition.OUT_PROGRESS || it in 0..<board.trackSteps else it in PawnPosition.YARD_PROGRESS..board.homeProgress }) {
                "A pawn is off the board"
            }
            require(rules.powerUps || (player.doubledRolls == 0 && player.callUps == 0 && player.shielded.isEmpty())) { "A power-up's effect without power-ups" }
            require(player.doubledRolls in 0..PowerUp.DOUBLED_ROLLS && player.callUps >= 0 && player.shielded.all { it in player.pawns.indices }) { "A power-up's effect doesn't fit" }
            require(player.turns >= 0 && player.captures >= 0 && player.timesCaptured >= 0 && player.squaresMoved >= 0) { "A negative count" }
            require(player.capturesOf.all { (whose, count) -> whose in 0..<playerCount && count > 0 } && player.capturesOf.values.sum() <= player.captures) {
                "The captures by player don't fit"
            }
            require(player.rolls.all { (face, count) -> face in 1..rules.dieFaces && count > 0 }) { "The rolls by face don't fit" }
            require(player.powerUpsTaken.values.all { it > 0 } && (rules.powerUps || player.powerUpsTaken.isEmpty())) { "The power-ups taken don't fit" }
            require(player.portalsTaken >= 0 && (rules.portals || player.portalsTaken == 0)) { "The portals taken don't fit" }
            require(player.doubles >= 0 && (rules.dice > 1 || player.doubles == 0)) { "The doubles don't fit" }
        }
        val current = obj.int("current")
        require(current in 0..<playerCount) { "No player $current to play" }
        val finishingOrder = obj.array("finishingOrder").ints()
        val roundsPlayed = if (rules.suddenDeath) obj.int("roundsPlayed") else 0
        require(roundsPlayed >= 0) { "Negative rounds" }
        val lostSquares = if ("lostSquares" in obj) obj.array("lostSquares").ints().toSet() else emptySet()
        val justLost = if ("justLost" in obj) obj.array("justLost").ints() else emptyList()
        val suddenDeathTurns = obj.intOrNull("suddenDeathTurns") ?: 0
        val overtimeRound = obj.intOrNull("overtimeRound")
        require(overtimeRound == null || (rules.suddenDeath && overtimeRound in 0..roundsPlayed)) { "Sudden death came after the rounds played" }
        require(lostSquares.isEmpty() || suddenDeathTurns >= Cataclysm.STARTS) { "Squares lost before the Cataclysm" }
        require(lostSquares.all { it in 0..<board.trackLength } && lostSquares.containsAll(justLost) && board.trackLength - lostSquares.size > rules.dieFaces) {
            "The squares lost don't fit the track"
        }
        require(players.all { side -> side.pawns.none { it in 0..<board.trackSteps && board.trackSquare(side.seat, it) in lostSquares } }) { "A pawn is on a lost square" }
        val knockedOut = if ("knockedOut" in obj) obj.array("knockedOut").ints() else emptyList()
        require(knockedOut.distinct() == knockedOut && knockedOut.toSet() == players.indices.filter { players[it].pawnsLeft == 0 }.toSet()) {
            "The players knocked out aren't those with no pawn left"
        }
        // Sudden death's second stage comes sooner as players are knocked out, and the Cataclysm at once with the last pawns.
        val secondStage = rules.suddenDeathRound(GameRules.NOWHERE_SAFE_STAGE, playerCount - knockedOut.size)
        require(suddenDeathTurns == 0 || (suddenDeathTurns > 0 && rules.suddenDeath && (roundsPlayed >= secondStage || players.sumOf { it.pawnsLeft } <= Cataclysm.LAST_PAWNS))) {
            "Turns of sudden death before it came"
        }
        val powerUps = if (rules.powerUps) {
            obj.objectList("powerUps").associate { it.int("square") to storedId<PowerUp>(it.string("kind")) }
        } else {
            emptyMap()
        }
        require(powerUps.keys.all { it in 0..<board.trackLength && !board.isSafe(it) }) { "A power-up is off the track or on a safe square" }
        val turnsToPowerUp = if (rules.powerUps) obj.intOrNull("turnsToPowerUp") ?: PowerUp.MOST_TURNS else 0
        require(!rules.powerUps || turnsToPowerUp in 1..PowerUp.MOST_TURNS) { "A power-up is due at a time that doesn't fit" }
        val claimed = if ("claimed" in obj) {
            obj.array("claimed").items.associate { item ->
                val (square, player) = (item as? JsonArray)?.ints()?.takeIf { it.size == 2 } ?: throw JsonParseException("A claimed square isn't a pair")
                square to player
            }
        } else {
            emptyMap()
        }
        require(claimed.isEmpty() || rules.claims && claimed.all { (square, player) -> square in 0..<board.trackLength && !board.isStart(square) && player in players.indices }) {
            "A square is claimed off the track, on a start square, or by nobody"
        }
        val ghosts = if (rules.ghosts) obj.array("ghosts").ints() else emptyList()
        require(ghosts.size == (if (rules.ghosts) Ghosts.count(playerCount) else 0) && ghosts.all { it in 0..<board.trackLength }) { "The ghosts aren't on the track" }
        val turnsSinceGhost = if (rules.ghosts) obj.int("turnsSinceGhost") else 0
        require(turnsSinceGhost >= 0) { "Negative turns" }
        fun ghostMoveAt(key: String) = obj.objOrNull(key)?.takeIf { rules.ghosts }?.let { move ->
            GhostMove(move.int("ghost"), move.int("from"), move.int("steps"), decodePawns(move.array("caught"))).also {
                require(it.ghost in ghosts.indices && it.steps != 0) { "A ghost's move doesn't fit" }
            }
        }
        val ghostMove = ghostMoveAt("ghostMove")
        // Absent in a game saved before a pawn pushed a ghost.
        val ghostPush = ghostMoveAt("ghostPush")
        // Absent before the first pawn came out, and in a game saved before it was kept: counted from the next to come out.
        val pityFrom = if ("pityFrom" in obj) obj.array("pityFrom").ints() else null
        require(pityFrom == null || (pityFrom.size == playerCount && pityFrom.indices.all { pityFrom[it] in 0..players[it].turns })) { "The turns a free pawn counts from don't fit" }
        // A Portals game saved before its portals moved has the board's own, and no seed: the first drawn from 0.
        val portals = if (rules.portals) decodePortals(obj, board) else emptyList()
        // Absent in a game saved before a game had one pair, whose openings are all past the guarded ones.
        val portalOpenings = if (rules.portals) obj.intOrNull("portalOpenings") ?: Portals.GUARDED_OPENINGS else 0
        require(portalOpenings >= 0) { "The portals' openings don't fit" }
        val seed = when {
            !rules.hasChances -> 0
            rules.portals && "portals" !in obj -> 0
            else -> obj.string("seed").toLongOrNull() ?: throw JsonParseException("The seed isn't a number")
        }
        // An ended game: every player placed (the last ones as they stood, where it stopped at its first winner).
        if (obj.flag("finished")) {
            require(finishingOrder.sorted() == players.indices.toList()) { "An ended game hasn't placed every player" }
            return GameState(
                mode = mode,
                rules = rules,
                players = players,
                current = current,
                phase = TurnPhase.Finished,
                finishingOrder = finishingOrder,
                roundsPlayed = roundsPlayed,
                knockedOut = knockedOut,
                portals = portals,
                portalOpenings = portalOpenings,
                powerUps = powerUps,
                turnsToPowerUp = turnsToPowerUp,
            claimed = claimed,
                ghosts = ghosts,
                turnsSinceGhost = turnsSinceGhost,
                ghostMove = ghostMove,
                ghostPush = ghostPush,
                pityFrom = pityFrom,
                lostSquares = lostSquares,
                justLost = justLost,
                suddenDeathTurns = suddenDeathTurns,
                overtimeRound = overtimeRound,
                seed = seed,
                lastEvent = obj.objOrNull("lastEvent")?.let { decodeEvent(it, playerCount) },
            )
        }
        require(finishingOrder.distinct() == finishingOrder && finishingOrder.all { players.getOrNull(it)?.isFinished(board) == true }) {
            "The finishing order isn't the finished players"
        }
        // The placed players are those of every team that's home (a player alone is a team of one), and only them.
        val members = players.indices.groupBy(rules::teamOf)
        val homeTeams = members.filterValues { team -> team.all { players[it].isFinished(board) } }.keys
        require(finishingOrder.toSet() == homeTeams.flatMap { members.getValue(it) }.toSet()) { "The finishing order isn't the players home" }
        require(members.keys.count { it !in homeTeams } > 1) { "A finished game is never saved" }
        require(members.values.count { team -> !knockedOut.containsAll(team) } > 1) { "A finished game is never saved" }
        require(current !in knockedOut) { "A player with no pawn left has the turn" }
        require(current !in finishingOrder) { "A finished player has the turn" }
        require(!(players[current].isFinished(board) && (rules.teams == null || !rules.rollForPartners))) { "A player with every pawn home has the turn" }
        val waiting = GameState(
            mode = mode,
            rules = rules,
            players = players,
            current = current,
            phase = TurnPhase.AwaitingRoll,
            rollAgainRun = obj.int("rollAgainRun"),
            rollingAgain = obj.flag("rollingAgain"),
            yardTriesUsed = obj.intOrNull("yardTriesUsed") ?: 0,
            finishingOrder = finishingOrder,
            roundsPlayed = roundsPlayed,
            knockedOut = knockedOut,
            portals = portals,
            portalOpenings = portalOpenings,
            powerUps = powerUps,
            turnsToPowerUp = turnsToPowerUp,
            claimed = claimed,
            ghosts = ghosts,
            turnsSinceGhost = turnsSinceGhost,
            ghostMove = ghostMove,
            ghostPush = ghostPush,
            pityFrom = pityFrom,
            lostSquares = lostSquares,
            justLost = justLost,
            suddenDeathTurns = suddenDeathTurns,
            overtimeRound = overtimeRound,
            seed = seed,
            lastEvent = obj.objOrNull("lastEvent")?.let { decodeEvent(it, playerCount) },
        )
        require(waiting.rollAgainRun >= 0 && rules.rollAgainLimit?.let { waiting.rollAgainRun < it } != false) { "Rolled again too often" }
        require(waiting.yardTriesUsed in 0..<rules.yardTries) { "Tried to leave the yard too often" }
        if (obj.flag("free")) {
            val free = LudoEngine.pityMoves(waiting)
            require(free.isNotEmpty() && obj.intOrNull("roll") == null) { "A pawn waiting to come out free that isn't due one" }
            return waiting.copy(phase = TurnPhase.AwaitingMove(roll = 0, moves = free, dice = emptyList(), rolled = emptyList()))
        }
        val roll = obj.intOrNull("roll") ?: return waiting
        val dice = if (rules.dice > 1) obj.array("dice").ints() else listOf(roll)
        require(dice.isNotEmpty() && dice.size <= rules.dice && dice.first() == roll && dice.all { it in 1..rules.dieFaces }) { "A roll of $dice" }
        val swapping = obj.flag("swapping")
        val moves = if (swapping) swapMoves(waiting, dice) else LudoEngine.movesForDice(waiting, dice)
        require(moves.isNotEmpty()) { "A roll of $dice waiting for a move has none" }
        // One die's roll has earned another if it's a roll-again roll; two dice say so, as does a Swap, whose landing may have captured.
        val earned = if (rules.dice > 1 || swapping) obj.flag("earned") else roll in rules.rollAgainRolls
        val rolled = if (rules.dice > 1) obj.array("rolled").ints() else dice
        require(rolled.size == rules.dice && dice.all { it in rolled }) { "Dice $dice aren't of the roll $rolled" }
        return waiting.copy(phase = TurnPhase.AwaitingMove(roll, moves, dice = dice, earned = earned, rolled = rolled, swapping = swapping))
    }

    /** The choices of the pawn that [state]'s last event landed on a Swap, with [dice] still to move. */
    private fun swapMoves(state: GameState, dice: List<Int>): List<Move> {
        val landed = state.lastEvent as? GameEvent.Moved
        require(state.rules.powerUps && landed != null && landed.player == state.current && landed.effect == PowerUpEffect(PowerUp.SWAP)) { "A Swap that no move landed on" }
        val owner = landed.move.ownerIn(state)
        val at = state.players[owner].pawns.getOrNull(landed.move.pawn)
        require(at == landed.move.to && at in 0..<state.board.trackSteps) { "The pawn to swap isn't where it landed" }
        require(if (state.rules.dice > 1) landed.move.roll in dice else landed.move.roll == null) { "A Swap by a die not of $dice" }
        return LudoEngine.swapMoves(state, owner, landed.move.pawn, landed.move.roll)
    }

    private fun encodeLogEntry(entry: LogEntry): JsonObject = buildJsonObject {
        put("event", encodeEvent(entry.event))
        put("at", entry.atEpochMillis)
        entry.place?.let { put("place", it) }
        if (entry.haunted.isNotEmpty()) put("haunted", encodePawns(entry.haunted))
        if (entry.vanished > 0) put("vanished", entry.vanished)
        if (entry.ghostPushed > 0) put("ghostPushed", entry.ghostPushed)
        entry.turn?.let { put("turn", it) }
    }

    private fun decodeLogEntry(obj: JsonObject, playerCount: Int): LogEntry = LogEntry(
        event = decodeEvent(obj.obj("event"), playerCount),
        atEpochMillis = obj.long("at"),
        place = obj.intOrNull("place")?.also { require(it in 1..playerCount) { "No place $it" } },
        haunted = decodePawnsIn(obj, "haunted").also { pawns -> require(pawns.all { it.player in 0..<playerCount }) { "No player in $pawns" } },
        vanished = obj.intOrNull("vanished") ?: 0,
        ghostPushed = obj.intOrNull("ghostPushed")?.also { require(it >= 0) { "A ghost pushed $it tiles" } } ?: 0,
        turn = obj.intOrNull("turn")?.also { require(it > 0) { "No turn $it" } },
    )

    private fun encodeEvent(event: GameEvent): JsonObject = buildJsonObject {
        val (kind, roll) = when (event) {
            is GameEvent.Rolled -> "rolled" to event.roll
            is GameEvent.NoMove -> "noMove" to event.roll
            is GameEvent.RollAgainLimit -> "rollAgainLimit" to event.roll
            is GameEvent.Moved -> "moved" to event.roll
        }
        put("kind", kind)
        put("player", event.player)
        put("roll", roll)
        val second = when (event) {
            is GameEvent.Rolled -> event.second
            is GameEvent.NoMove -> event.second
            is GameEvent.RollAgainLimit -> event.second
            is GameEvent.Moved -> null
        }
        second?.let { put("second", it) }
        if (event is GameEvent.NoMove && event.triesLeft > 0) put("triesLeft", event.triesLeft)
        if (event is GameEvent.Moved) {
            put("pawn", event.move.pawn)
            put("from", event.move.from)
            put("to", event.move.to)
            put("captures", encodePawns(event.move.captures))
            event.move.owner?.let { put("owner", it) }
            event.move.roll?.let { put("die", it) }
            event.move.via?.let { put("via", it) }
            event.move.swap?.let { put("swap", encodePawns(listOf(it))) }
            if (event.move.skipped.isNotEmpty()) put("skipped", jsonInts(event.move.skipped))
            event.move.bouncedFrom?.let { put("bouncedFrom", it) }
            if (event.move.brokenShields.isNotEmpty()) put("brokenShields", encodePawns(event.move.brokenShields))
            if (event.move.free) put("free", true)
            event.effect?.let { effect ->
                put("effect", buildJsonObject {
                    put("kind", effect.powerUp.id)
                    effect.movedTo?.let { put("movedTo", it) }
                    if (effect.captures.isNotEmpty()) put("captures", encodePawns(effect.captures))
                    if (effect.brokenShields.isNotEmpty()) put("brokenShields", encodePawns(effect.brokenShields))
                    effect.swapped?.let { put("swapped", encodePawns(listOf(it))) }
                    effect.calledUp?.let { put("calledUp", it) }
                    if (effect.banked) put("banked", true)
                    if (effect.nobodyToSwap) put("nobodyToSwap", true)
                    if (effect.runRestarted) put("runRestarted", true)
                })
            }
            put("finished", event.finished)
            if (event.rollsAgain) put("rollsAgain", true)
            if (event.knockedOut.isNotEmpty()) put("knockedOut", jsonInts(event.knockedOut))
            if (event.recalled.isNotEmpty()) put("recalled", encodePawns(event.recalled))
        }
    }

    private fun decodeEvent(obj: JsonObject, playerCount: Int): GameEvent {
        val player = obj.int("player")
        require(player in 0..<playerCount) { "No player $player acted" }
        val roll = obj.int("roll")
        return when (val kind = obj.string("kind")) {
            "rolled" -> GameEvent.Rolled(player, roll, obj.intOrNull("second"))
            "noMove" -> GameEvent.NoMove(player, roll, triesLeft = obj.intOrNull("triesLeft") ?: 0, second = obj.intOrNull("second"))
            "rollAgainLimit" -> GameEvent.RollAgainLimit(player, roll, obj.intOrNull("second"))
            "moved" -> GameEvent.Moved(
                player = player,
                roll = roll,
                move = Move(
                    pawn = obj.int("pawn"),
                    from = obj.int("from"),
                    to = obj.int("to"),
                    captures = decodePawns(obj.array("captures")),
                    owner = obj.intOrNull("owner")?.also { require(it in 0..<playerCount) { "No player $it owns the pawn" } },
                    roll = obj.intOrNull("die"),
                    via = obj.intOrNull("via"),
                    swap = decodePawnsIn(obj, "swap").firstOrNull()?.also { require(it.player in 0..<playerCount) { "No player ${it.player} to swap with" } },
                    skipped = if ("skipped" in obj) obj.array("skipped").ints() else emptyList(),
                    bouncedFrom = obj.intOrNull("bouncedFrom"),
                    brokenShields = decodePawnsIn(obj, "brokenShields"),
                    free = obj.flag("free"),
                ),
                finished = obj.boolean("finished"),
                rollsAgain = obj.flag("rollsAgain"),
                knockedOut = if ("knockedOut" in obj) obj.array("knockedOut").ints().also { out -> require(out.all { it in 0..<playerCount }) { "No player in $out" } } else emptyList(),
                effect = obj.objOrNull("effect")?.let(::decodeEffect),
                recalled = decodePawnsIn(obj, "recalled").also { pawns -> require(pawns.all { it.player in 0..<playerCount }) { "No player in $pawns" } },
            )
            else -> throw JsonParseException("Unknown event \"$kind\"")
        }
    }

    private fun decodeEffect(obj: JsonObject): PowerUpEffect = PowerUpEffect(
        powerUp = storedId(obj.string("kind")),
        movedTo = obj.intOrNull("movedTo"),
        captures = decodePawnsIn(obj, "captures"),
        brokenShields = decodePawnsIn(obj, "brokenShields"),
        swapped = decodePawnsIn(obj, "swapped").firstOrNull(),
        calledUp = obj.intOrNull("calledUp"),
        banked = obj.flag("banked"),
        nobodyToSwap = obj.flag("nobodyToSwap"),
        runRestarted = obj.flag("runRestarted"),
    )

    /** Pawns as (player, pawn) pairs. */
    private fun encodePawns(pawns: List<PawnRef>): JsonArray = JsonArray(pawns.map { jsonInts(listOf(it.player, it.pawn)) })

    private fun encodeGhostMove(move: GhostMove): JsonObject = buildJsonObject {
        put("ghost", move.ghost)
        put("from", move.from)
        put("steps", move.steps)
        put("caught", encodePawns(move.caught))
    }

    private fun decodePawns(array: JsonArray): List<PawnRef> = array.items.map { item ->
        val pair = (item as? JsonArray)?.ints()?.takeIf { it.size == 2 } ?: throw JsonParseException("A pawn isn't a pair")
        PawnRef(pair[0], pair[1])
    }

    /** [decodePawns] of [obj]'s [key]: none where it's absent. */
    private fun decodePawnsIn(obj: JsonObject, key: String): List<PawnRef> = if (key in obj) decodePawns(obj.array(key)) else emptyList()

    private inline fun <reified E> storedId(id: String): E where E : Enum<E>, E : StoredId =
        storedIdOf<E>(id) ?: throw JsonParseException("Unknown ${E::class.simpleName} \"$id\"")
}
