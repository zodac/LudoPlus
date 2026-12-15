package net.zodac.ludoplus.ui.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlin.random.Random
import kotlin.time.TimeSource
import kotlin.uuid.Uuid
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.zodac.ludoplus.app.AchievementUnlocker
import net.zodac.ludoplus.app.AppContainer
import net.zodac.ludoplus.data.game.InProgressGameRepository
import net.zodac.ludoplus.data.orNullOnFailure
import net.zodac.ludoplus.data.records.GameRecordRepository
import net.zodac.ludoplus.data.settings.SettingsRepository
import net.zodac.ludoplus.game.AchievementEngine
import net.zodac.ludoplus.game.AchievementMemory
import net.zodac.ludoplus.game.AchievementTracker
import net.zodac.ludoplus.game.AchievementUpdate
import net.zodac.ludoplus.game.CpuStrategy
import net.zodac.ludoplus.game.GameFeats
import net.zodac.ludoplus.game.GameState
import net.zodac.ludoplus.game.LogNote
import net.zodac.ludoplus.game.LogNoteKind
import net.zodac.ludoplus.game.LudoEngine
import net.zodac.ludoplus.game.Move
import net.zodac.ludoplus.game.MoveLog
import net.zodac.ludoplus.game.PawnRef
import net.zodac.ludoplus.game.StartedGame
import net.zodac.ludoplus.game.TurnPhase
import net.zodac.ludoplus.game.TutorialScript
import net.zodac.ludoplus.game.TutorialStep
import net.zodac.ludoplus.game.localHourOfDay
import net.zodac.ludoplus.game.newTopScoreSeats
import net.zodac.ludoplus.game.nowEpochMillis
import net.zodac.ludoplus.game.style.SavedStyles
import net.zodac.ludoplus.model.AchievementCounter
import net.zodac.ludoplus.model.PlayerColour
import net.zodac.ludoplus.model.PlayerConfig
import net.zodac.ludoplus.model.PlayerType
import net.zodac.ludoplus.model.duplicateHumanNameSlots
import net.zodac.ludoplus.model.resolvePlayerName
import net.zodac.ludoplus.model.sanitizePlayerName
import net.zodac.ludoplus.model.withHouseRules
import net.zodac.ludoplus.netplay.GuestState
import net.zodac.ludoplus.netplay.HostedRoom
import net.zodac.ludoplus.netplay.LinkFailure
import net.zodac.ludoplus.netplay.LobbySeat
import net.zodac.ludoplus.netplay.NetCodec
import net.zodac.ludoplus.netplay.Netplay
import net.zodac.ludoplus.netplay.NoNetplay
import net.zodac.ludoplus.online.OnlineSyncRequests

/**
 * The play graph's state: the setup form, and the game it starts. Shared by the setup screen and the game screen, so a
 * game never travels through navigation arguments.
 *
 * The die is drawn from [random]. A CPU player's turn plays itself with its difficulty's [CpuStrategy], waiting before
 * each roll and move for the screen to finish showing the last one ([GamePacing], set by the screen).
 *
 * The game is saved to [savedGame] as it starts and after every roll and move, and the save is cleared when it finishes,
 * as it is written to the game [records].
 * Its play time ([StartedGame.playMillis]) counts, by [elapsedMillis], only while it's on screen and not held.
 *
 * Given a [tutorial], it plays that guided game instead ([startTutorial]): every roll and move is the script's, only the
 * step's own action is taken, and nothing is kept (no save, no records, no setup saved, and no achievements).
 *
 * Every step of a game is shown to an [AchievementTracker], and what it earns player 1 goes to [achievements] (none
 * without one): a new game's start, at [localHour] of its start time, and a saved game's continuing too.
 */
class GameViewModel(
    private val settingsRepository: SettingsRepository,
    private val savedGame: InProgressGameRepository,
    private val records: GameRecordRepository,
    private val random: Random = Random.Default,
    private val elapsedMillis: () -> Long = monotonicMillis(),
    private val now: () -> Long = ::nowEpochMillis,
    private val tutorial: TutorialScript? = null,
    private val achievements: AchievementUnlocker? = null,
    private val localHour: (epochMillis: Long) -> Int = ::localHourOfDay,
    /** Whether this is a debug build: superuser mode ([onDieLongPressed]) never activates without it. */
    private val isDebugBuild: Boolean = false,
    /** The player's Styles picks ([net.zodac.ludoplus.app.AppContainer.savedStyles]): null until loaded, or none at all in a test. */
    val savedStyles: StateFlow<SavedStyles?> = MutableStateFlow(null),
    /** Where a finished game asks for an online sync: the app's ([AppContainer.syncRequests]), or, in a test, none heard. */
    private val syncRequests: OnlineSyncRequests = OnlineSyncRequests(),
    /** The app's way online ([net.zodac.ludoplus.netplay.LocalNetplay]): Continue opens a room this phone left again over it. */
    private val netplay: Netplay = NoNetplay,
) : ViewModel() {

    private var pacing = GamePacing()

    /** How long a CPU waits on the screen's animations: set by the screen from the motion settings. */
    fun setPacing(pacing: GamePacing) {
        this.pacing = pacing
    }

    val setupForm = GameSetupForm()

    private val _game = MutableStateFlow<StartedGame?>(null)

    /** The game being played, or null before one is started. */
    val game: StateFlow<StartedGame?> = _game.asStateFlow()

    private var cpuTurn: Job? = null

    private val _newTopScore = MutableStateFlow<NewTopScore?>(null)

    /** The last game finished here whose winner topped its board ([newTopScoreSeats]), for Game Over to mark; null for none. */
    val newTopScore: StateFlow<NewTopScore?> = _newTopScore.asStateFlow()

    /** Whether the game is in front of the player, and not held under a dialog - see [setForeground]. */
    private val foreground = MutableStateFlow(true)
    private var onScreen = true
    private var held = false

    /**
     * Freezes the CPU's turn while the game isn't on screen (the app in the background): it stops where it is and
     * carries on when the player is back, rather than playing out behind their back. Every wait goes through
     * [pausableDelay]; one already under way starts again on return.
     */
    fun setForeground(value: Boolean) {
        onScreen = value
        foregroundChanged()
    }

    /** Holds the CPU's turn while a dialog over the game (the leave confirmation) is up, as if off screen. */
    fun setHeld(value: Boolean) {
        held = value
        foregroundChanged()
    }

    /** When the play time last counted from, while a game is on screen and not over; null otherwise. */
    private var playMark: Long? = null

    /** How long the game has been played up to now: [StartedGame.playMillis], and the time since it was last brought up to date. */
    fun playMillis(): Long = (_game.value?.playMillis ?: 0) + (playMark?.let { elapsedMillis() - it } ?: 0)

    private fun foregroundChanged() {
        val value = onScreen && !held
        if (value == foreground.value) return
        foreground.value = value
        val game = _game.value ?: return
        if (value) {
            if (!game.state.isFinished) playMark = elapsedMillis()
        } else {
            // Leaving the screen: what was played so far is saved with it, and counted.
            commit(game)
            playMark = null
            tracker?.let { record(it.flush()) }
        }
    }

    /**
     * [game] with the time played since [playMark] added, which then counts from now (none once it's over), and that
     * time noted for any player who has just been placed or knocked out: the last one too, as the game ends.
     */
    private fun withPlayTime(game: StartedGame): StartedGame {
        val timed = playMark?.let { mark ->
            val time = elapsedMillis()
            playMark = time.takeUnless { game.state.isFinished }
            game.copy(playMillis = game.playMillis + (time - mark))
        } ?: game
        val finished = (timed.state.finishingOrder + timed.state.knockedOut).distinct().filter { it !in timed.finishMillis }
        return if (finished.isEmpty()) timed else timed.copy(finishMillis = timed.finishMillis + finished.associateWith { timed.playMillis })
    }

    /** Makes [game] the one being played, with its play time brought up to date, and saves it, or clears the save once it's over. */
    private fun commit(game: StartedGame) {
        val previous = _game.value
        val wasFinished = previous?.state?.isFinished == true
        val sameGame = game.isSameGameAs(previous)
        if (!sameGame || previous?.state != game.state) settle(game.state.takeIf { sameGame })
        // A game new here (started, brought back, or a guest's first) comes with its own log.
        val logged = if (sameGame && previous != null) game.copy(log = MoveLog.next(previous.log, previous.state, game.state, now()), notes = previous.notes) else game
        val stepped = if (sameGame && previous?.state != game.state) logged.copy(steps = game.steps + 1) else logged
        val timed = withPlayTime(stepped)
        GameBreadcrumbs.event(before = previous?.state?.lastEvent?.takeIf { sameGame }, event = timed.state.lastEvent)
        _game.value = timed
        // The tutorial keeps nothing.
        if (tutorial != null) return
        hosting.gameChanged(timed)
        val played = timed.state.takeIf { sameGame && previous?.state != it }
        tracker?.let { record(it.playTime(timed.playMillis, timed.state), after = played) }
        // A guest's game is the host's to keep: nothing to save here, but its own seat's records.
        if (timed.guestSeat != null) {
            if (timed.state.isFinished && !wasFinished) {
                recordFinished(timed)
                forgetJoinedGame()
            }
            return
        }
        if (!timed.state.isFinished) {
            // With what the tracker has kept, for the game continued from it to earn as this one would.
            savedGame.save(timed.copy(achievements = tracker?.memory()))
            return
        }
        savedGame.clear(finished = timed)
        if (!wasFinished) recordFinished(timed)
    }

    private val _settled = MutableStateFlow(true)

    /**
     * Whether the screen has played out the last action (the die's tumble, a pawn's move, a ghost's drift, squares vanishing): until then a
     * person can't roll, so that nobody rolls while the pawn before is still on its way. Always true in the tutorial, whose
     * steps wait for it themselves.
     */
    val settled: StateFlow<Boolean> = _settled.asStateFlow()
    private var settling: Job? = null

    private val _actionShown = MutableStateFlow(true)

    /**
     * Whether the screen has shown the last action itself (its roll, or its pawn's move, but not a ghost's drift or squares
     * vanishing after it): until then, a turn it passed on isn't shown as the next player's. In the tutorial too.
     */
    val actionShown: StateFlow<Boolean> = _actionShown.asStateFlow()
    private var showingAction: Job? = null

    /** The action that brought the game to [state] is being played out; null for a game new here, with none to play. */
    private fun settle(state: GameState?) {
        showAction(state)
        settling?.cancel()
        val playOut = if (state == null || tutorial != null) 0 else pacing.playOutMillis(state)
        _settled.value = playOut == 0L
        if (playOut == 0L) return
        settling = viewModelScope.launch {
            pausableDelay(playOut)
            _settled.value = true
        }
    }

    /** The action that brought the game to [state] is being shown; null for a game new here. */
    private fun showAction(state: GameState?) {
        showingAction?.cancel()
        val millis = pacing.actionMillis(state)
        _actionShown.value = millis == 0L
        if (millis == 0L) return
        showingAction = viewModelScope.launch {
            pausableDelay(millis)
            _actionShown.value = true
        }
    }

    /** Writes the finished [game]'s records, once. */
    private fun recordFinished(game: StartedGame) {
        val endedAt = now()
        // Written even if the screen is left at once (it starts at once, on the main thread's immediate dispatcher).
        // One that fails costs this game's records, not the app.
        viewModelScope.launch {
            withContext(NonCancellable) {
                orNullOnFailure {
                    // The board as it was before this game's own row.
                    val topped = newTopScoreSeats(game, records.bestScore(game.state.mode, game.players.size))
                    _newTopScore.value = topped.takeIf { it.isNotEmpty() }?.let { NewTopScore(game.startedAtEpochMillis, it) }
                    records.recordGame(game, endedAt)
                    // Each mode finished counts towards Grand Tour, whichever game it was in.
                    if (!game.state.rules.hasHouseRules) record(GameFeats(levels = mapOf(AchievementCounter.MODES_FINISHED to records.modesFinished())), after = game.state)
                }
            }
            // The win reaches the online leaderboards, and the record the cloud save.
            syncRequests.request()
        }
    }

    /** [delay] that doesn't run while [foreground] is false - see [setForeground]. */
    private suspend fun pausableDelay(millis: Long) {
        while (true) {
            foreground.first { it }
            if (withTimeoutOrNull(millis) { foreground.first { !it } } == null) return
        }
    }

    /** Whether leaving a game that isn't over asks first (Settings' "Confirm leaving game"). */
    val confirmBeforeLeavingGame: StateFlow<Boolean> =
        settingsRepository.confirmBeforeLeavingGame.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Whether the game screen shows its move log (Settings' "Move log"). */
    val showMoveLog: StateFlow<Boolean> = settingsRepository.showMoveLog.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Whether a game started now stops at its first winner (Settings' "Stop at first winner"). */
    private val stopAtFirstWinner: StateFlow<Boolean> =
        settingsRepository.stopAtFirstWinner.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        // The house rules unlock with a first finished game; records that can't be read leave them locked.
        viewModelScope.launch {
            val saved = settingsRepository.snapshot()
            savedOnlineName = saved.onlineName
            setupForm.restore(saved, houseRulesUnlocked = orNullOnFailure { records.hasFinishedGame() } ?: false)
        }
    }

    /**
     * Starts a game from the setup form, saving its choices for next time. False while the form can't start one (it
     * hasn't been restored yet, or two humans share a name).
     */
    fun startGame(defaultName: (slot: Int) -> String): Boolean = startGame(defaultName, lobby = null)

    /**
     * Game Over's Play Again: [startGame]; in a game this phone hosts, with the same guests in their seats (the CPU playing
     * a seat whose phone left, until it's back), sent to them as it starts. A guest's phone can't: the host plays again for everyone.
     */
    fun playAgain(defaultName: (slot: Int) -> String): Boolean {
        if (joining.isJoined) return false
        val seats = hosting.playAgainSeats() ?: return startGame(defaultName)
        return startGame(defaultName, seats)
    }

    /**
     * [startGame], with each Online seat's player named and coloured as they took it in the [lobby].
     */
    private fun startGame(defaultName: (slot: Int) -> String, lobby: List<LobbySeat>?): Boolean {
        if (!setupForm.setupRestored.value) return false
        val setup = setupForm.setup.value
        if (setup.duplicateNameSlots(defaultName).isNotEmpty()) return false
        val players = setupForm.playerConfigs(defaultName).mapIndexed { seat, player ->
            val taken = lobby?.getOrNull(seat)?.takeIf { player.type == PlayerType.ONLINE }
            when {
                // This phone's own seat, in a game it hosts: named as the lobby showed it.
                seat == 0 && lobby != null -> player.copy(name = hostedName ?: player.name)
                taken == null -> player
                else -> player.copy(name = taken.name ?: player.name, colour = taken.colour)
            }
        }
        val mode = setup.gameMode
        cpuTurn?.cancel()
        val previousGame = _game.value?.state
        val startedAt = now()
        playMark = elapsedMillis().takeIf { foreground.value }
        val started = newGame(
            setup,
            players,
            stopAtFirstWinner.value,
            // Drawn only where the rules need it.
            seed = if (mode.rules.hasChances) random.nextLong() else 0,
            startedAtEpochMillis = startedAt,
            id = Uuid.random().toHexString(),
        )
        GameBreadcrumbs.started(started)
        // A game started here is the one Continue brings back, not one joined or hosted and left before it.
        if (tutorial == null) {
            forgetJoinedGame()
            if (lobby == null) forgetHostedRoom()
        }
        tracker = AchievementTracker(players)
        record(AchievementEngine.atGameStart(players, previousGame, localHour(startedAt), game = started.state))
        commit(started)
        viewModelScope.launch { setup.saveTo(settingsRepository) }
        playCpuTurn()
        return true
    }

    /**
     * Brings back the saved game, for Continue, or after Android ended the app while the game was in the background.
     * False with none to bring back (one that can't be read is removed): the screen goes back to the menu.
     */
    suspend fun resumeGame(): Boolean {
        val saved = savedGame.load() ?: return false
        if (_game.value != null) return true
        // An online game this phone hosted and left opens its room again, paused until its guests are back; one whose room
        // isn't kept, or with no way online, is played on here, the CPU playing its guests' seats.
        val room = if (saved.players.any { it.type == PlayerType.ONLINE } && netplay.available) hostedRoom() else null
        val game = (if (room != null) saved else saved.withoutOnlineSeats()).copy(achievements = null)
        forgetJoinedGame()
        if (room == null) forgetHostedRoom()
        playMark = elapsedMillis().takeIf { foreground.value }
        _game.value = game
        GameBreadcrumbs.resumed(game)
        // Carrying on from what it had kept, where the save has it.
        tracker = AchievementTracker(game.players, mySeat = game.mySeat, memory = saved.achievements ?: AchievementMemory())
        record(AchievementEngine.atGameResume().earnableIn(game.state))
        if (room != null) {
            // Its guests left with this phone: not noted again, as they're waited for.
            notedAway = game.players.indices.filter { game.players[it].type == PlayerType.ONLINE }.toSet()
            hosting.reopen(netplay, game.players[game.mySeat].name, room, game)
        }
        playCpuTurn()
        return true
    }

    /** The room this phone hosted and left, as kept, if it can be read. */
    private suspend fun hostedRoom(): HostedRoom? = orNullOnFailure { settingsRepository.hostedRoom.first() }?.let(NetCodec::decodeRoom)

    /** Keeps [room], the one this phone hosts, for Continue to open again should this phone leave it; null forgets it. */
    private fun keepHostedRoom(room: HostedRoom?) {
        viewModelScope.launch { withContext(NonCancellable) { orNullOnFailure { settingsRepository.setHostedRoom(room?.let(NetCodec::encodeRoom)) } } }
    }

    /** Forgets the room this phone hosted and left, removing it from the relay: nobody will open it again. */
    private fun forgetHostedRoom() {
        keepHostedRoom(null)
        if (!hosting.isOpen) netplay.tidy()
    }

    /**
     * The room this phone hosted couldn't be opened again (gone, too old, or no way through): the game is no longer online,
     * the CPU playing its guests' seats, and its log says so.
     */
    private fun reopenFailed() {
        hosting.close()
        forgetHostedRoom()
        val game = _game.value ?: return
        commit(game.withoutOnlineSeats())
        note(LogNoteKind.OFFLINE)
        playCpuTurn()
    }

    /**
     * On a guest's phone whose host is gone for good (it ended the game, or didn't come back), carries the game on here,
     * offline: this phone's player in their seat, the CPU playing everyone else's. Continue brings it back like any game
     * played here.
     */
    fun playOnOffline() {
        val game = _game.value ?: return
        val seat = game.guestSeat ?: return
        if (game.state.isFinished || joining.guestState.value.let { it != GuestState.Lost && it != GuestState.Ended }) return
        joining.clear()
        forgetJoinedGame()
        val players = game.players.mapIndexed { index, player -> player.copy(type = if (index == seat) PlayerType.HUMAN else PlayerType.AI) }
        commit(game.copy(players = players, guestSeat = null, mySeat = seat))
        note(LogNoteKind.OFFLINE)
        playCpuTurn()
    }

    /**
     * The current player rolls the die, if it's a person's turn, the game is waiting for a roll, and the last action has
     * played out ([settled]). In the tutorial, only
     * at a roll step once it's shown, rolling the script's number.
     */
    fun roll() {
        val game = _game.value ?: return
        if (game.state.phase != TurnPhase.AwaitingRoll || game.currentPlaysElsewhere || !settled.value || hosting.paused.value) return
        // A guest's roll is the host's to make.
        if (joining.isJoined) {
            joining.roll()
            return
        }
        val guided = tutorialPlay
        if (guided == null) {
            update(rolled(game.state))
            return
        }
        update(guided.roll(game.state) ?: return)
    }

    /**
     * The current player moves [pawn] (a partner's, [owner]'s, when they roll for one; with two dice, by [die]; landed on a Swap, with [swap]), if it's a
     * person's turn and that pawn has a legal move. In the tutorial, only the move step's own pawn, once the step is shown.
     */
    fun move(pawn: Int, owner: Int? = null, die: Int? = null, swap: PawnRef? = null) {
        val game = _game.value ?: return
        val phase = game.state.phase
        if (phase !is TurnPhase.AwaitingMove || game.currentPlaysElsewhere || hosting.paused.value || phase.moves.none { it.pawn == pawn && it.owner == owner && (die == null || it.roll == die) && it.swap == swap }) return
        if (joining.isJoined) {
            joining.move(pawn, owner, die, swap)
            return
        }
        if (tutorialPlay?.allowsMove(pawn) == false) return
        update(LudoEngine.move(game.state, pawn, owner, die, swap))
    }

    /** The current player makes [move] ([move] by pawn, owner, die, and swap). */
    fun move(move: Move) = move(move.pawn, move.owner, move.roll, move.swap)

    private fun update(state: GameState) {
        val game = _game.value ?: return
        track(game.state, state)
        commit(game.copy(state = state))
        tutorialPlay?.advance()
        playCpuTurn()
    }

    /** What the game being played has earned so far: see [achievements]. Null in the tutorial, and before a game. */
    private var tracker: AchievementTracker? = null

    /** Shows the step from [before] to [after] to the [tracker], and records what it earned. */
    private fun track(before: GameState, after: GameState) {
        if (tutorial != null) return
        tracker?.let { record(it.observe(before, after), after) }
    }

    /** The last of the announcements still to be made: see [record]. */
    private var announcing: Job? = null

    /**
     * Records [feats] with [achievements], even if the screen is left at once (it starts at once, on the main thread's
     * immediate dispatcher). Each waits its turn in the unlocker, in the order played.
     *
     * Feats of the action that brought the game to [after] are recorded at once, but announced only once the screen has
     * played that action out, so that no banner tells of a roll before the die has settled. Leaving the game announces
     * them straight away. Announcements keep the order they were earned in.
     */
    private fun record(feats: GameFeats, after: GameState? = null) {
        val unlocker = achievements ?: return
        if (tutorial != null || feats.isEmpty) return
        val playOut = pacing.actionMillis(after)
        val before = announcing
        announcing = viewModelScope.launch {
            var update: AchievementUpdate? = null
            try {
                // Timed from now, however long the store takes.
                val shown = launch { if (playOut > 0) pausableDelay(playOut) }
                withContext(NonCancellable) { update = orNullOnFailure { unlocker.recordQuietly(feats) } }
                shown.join()
                before?.join()
            } finally {
                withContext(NonCancellable) { update?.let { orNullOnFailure { unlocker.announceStored(it) } } }
            }
        }
    }

    // ---- Superuser mode (debug builds only): see [SuperuserDice] ----

    private val superuser = SuperuserDice(available = isDebugBuild && tutorial == null, random = random)

    val superuserModeActive: StateFlow<Boolean> = superuser.active

    /** Whether the superuser's pick of the next roll is up. */
    val rollPickerShown: StateFlow<Boolean> = superuser.pickerShown

    /** The number the next roll will be, picked in superuser mode; null for a fair roll. */
    val nextRoll: StateFlow<Int?> = superuser.nextRoll

    val toastMessages: Flow<String> = superuser.toastMessages

    /** Whether superuser mode can be turned on here: a debug build's game, never the tutorial. */
    val hasSuperuserMode: Boolean
        get() = superuser.available

    /** A long press on the die, in a debug build: turns superuser mode on, then offers the next roll's number. */
    fun onDieLongPressed() = superuser.onDieLongPressed()

    /** The superuser's pick for the next roll ([value] on the die), or null to put the picker away with the roll left fair. */
    fun pickNextRoll(value: Int?) = superuser.pickNextRoll(value, _game.value?.state?.rules?.dieFaces)

    /** [state]'s next roll: the superuser's pick, once, or else a fair one. */
    private fun rolled(state: GameState): GameState = superuser.rolled(state)

    /** The game as the parts it hands a job to see it: [hosting] and [tutorialPlay]. */
    private val table = object : GameTable {
        override val scope get() = viewModelScope
        override val game get() = _game.value
        override suspend fun pausableDelay(millis: Long) = this@GameViewModel.pausableDelay(millis)
        override fun commit(game: StartedGame) = this@GameViewModel.commit(game)
        override fun update(state: GameState) = this@GameViewModel.update(state)
        override fun rolled(state: GameState) = this@GameViewModel.rolled(state)
        override fun playCpuTurn() = this@GameViewModel.playCpuTurn()
        override fun stopCpuTurn() {
            cpuTurn?.cancel()
            cpuTurn = null
        }
    }

    // ---- The tutorial: see [TutorialPlay] ----

    /** Whether this is the guided game: see [tutorial]. */
    val isTutorial: Boolean
        get() = tutorial != null

    /** The guided game being played: null outside one. */
    private val tutorialPlay: TutorialPlay? = tutorial?.let { TutorialPlay(it, table) { pacing } }

    /**
     * The tutorial's step for the coach card and the board: the one waited for, shown once the screen has played out the
     * action before it (the die's tumble, a pawn's move). Null outside a tutorial, and between parts.
     */
    val tutorialStep: StateFlow<TutorialStep?> = tutorialPlay?.step ?: MutableStateFlow(null)

    /** Which of [tutorial]'s parts is being played, from 0. */
    val tutorialPart: StateFlow<Int> = tutorialPlay?.part ?: MutableStateFlow(0)

    /** Every step of [tutorial], part after part: none outside one. */
    val tutorialSteps: List<TutorialStep>
        get() = tutorialPlay?.steps.orEmpty()

    /** How many parts [tutorial] has. */
    val tutorialParts: Int
        get() = tutorialPlay?.parts ?: 0

    /** The tutorial's Next button: see [TutorialPlay.next]. */
    fun tutorialNext() {
        tutorialPlay?.next()
    }

    /** Whether a tap on the tutorial's Next button is taken ([tutorialNext]). */
    val tutorialNextReady: StateFlow<Boolean> = tutorialPlay?.nextReady ?: MutableStateFlow(false)

    /**
     * Starts [tutorial]'s guided game from its first part: the player under their saved name for player 1 ([defaultName]
     * without one), and the CPU as [cpuName].
     */
    suspend fun startTutorial(defaultName: String, cpuName: String) {
        val guided = tutorialPlay ?: return
        if (_game.value != null) return
        setupForm.setupRestored.first { it }
        val name = setupForm.setup.value.playerSlots.first().name.trim().ifEmpty { defaultName }
        val players = listOf(
            PlayerConfig(1, PlayerType.HUMAN, name, colour = PlayerColour.defaultFor(TutorialScript.YOU)),
            PlayerConfig(2, PlayerType.AI, cpuName, colour = PlayerColour.defaultFor(TutorialScript.CPU)),
        )
        playMark = elapsedMillis().takeIf { foreground.value }
        commit(StartedGame(mode = guided.script.gameMode, players = players, state = guided.begin(), first = TutorialScript.YOU, startedAtEpochMillis = now()))
    }

    /** The coach card's back (-1) and forward (+1): the start of the part before or after, or of this one going back. */
    fun jumpToTutorialPart(direction: Int) {
        tutorialPlay?.jump(direction)
    }

    private var automaticMove: Job? = null

    /**
     * While a person played here (or on the host, an online guest) awaits a move with one choice, makes it for them
     * ([LudoEngine.automaticMove]) once the screen has caught up, unless they make it first. Never in the tutorial, and
     * never on a guest's phone: the host makes it.
     */
    private fun playAutomaticMove(game: StartedGame) {
        automaticMove?.cancel()
        automaticMove = null
        if (tutorial != null || game.guestSeat != null) return
        val move = LudoEngine.automaticMove(game.state) ?: return
        automaticMove = viewModelScope.launch {
            pausableDelay(pacing.waitAfter(game.state))
            if (_game.value?.state != game.state) return@launch
            automaticMove = null
            update(LudoEngine.move(game.state, move))
        }
    }

    /**
     * While a CPU player has the turn, it rolls, then moves with its strategy, each once the screen has caught up. While
     * anyone else has it, a move with no choice is made for them ([playAutomaticMove]). Never in the tutorial, whose CPU
     * plays by [tutorialNext].
     */
    private fun playCpuTurn() {
        // An online game everyone else has left waits for them (NetHosting.paused).
        if (tutorial != null || hosting.paused.value) return
        val game = _game.value ?: return
        if (!computerPlays(game)) {
            playAutomaticMove(game)
            return
        }
        if (game.state.isFinished || cpuTurn?.isActive == true) return
        cpuTurn = viewModelScope.launch {
            pausableDelay(pacing.waitAfter(game.state))
            val now = _game.value ?: return@launch
            // A guest back in its seat plays it again.
            if (!computerPlays(now)) {
                cpuTurn = null
                return@launch
            }
            val next = when (val phase = now.state.phase) {
                TurnPhase.AwaitingRoll -> rolled(now.state)
                is TurnPhase.AwaitingMove -> {
                    val strategy = CpuStrategy.of(now.players[now.state.current].difficulty)
                    val choice = strategy.choose(now.state, phase.moves, random)
                    LudoEngine.move(now.state, choice)
                }
                TurnPhase.Finished -> return@launch
            }
            track(now.state, next)
            commit(now.copy(state = next))
            cpuTurn = null
            playCpuTurn()
        }
    }

    // ---- Netplay (.claude/NETPLAY.md) ----

    /** This phone hosting an online game: see [openLobby]. */
    private val hosting = NetHosting(
        table,
        onAbandoned = { note(LogNoteKind.ABANDONED) },
        onRoomKept = ::keepHostedRoom,
        onReopenFailed = ::reopenFailed,
    )

    /**
     * Whether the online game this phone hosts is paused, every other phone having left it: nobody plays until one comes back,
     * or for [NetHosting.ABANDON_MILLIS], when it stops being online. Each pause is noted in the game's log.
     */
    val paused: StateFlow<Boolean> = hosting.paused

    /** Notes [kind] about the game as a whole in its log. */
    private fun note(kind: LogNoteKind) {
        val game = _game.value ?: return
        _game.value = game.copy(notes = game.notes + LogNote(kind, null, now(), game.log.size))
    }

    /** This phone in an online game another hosts: see [join]. */
    private val joining = NetJoining(viewModelScope, ::pausableDelay, ::showGuestGame, onOver = ::forgetJoinedGame)

    /** Forgets the online game this phone last joined: the menu's Continue no longer joins it again. */
    private fun forgetJoinedGame() {
        viewModelScope.launch { withContext(NonCancellable) { orNullOnFailure { settingsRepository.setJoinedGameCode(null) } } }
    }

    /** The join code of the online game this phone last joined and hasn't seen end, for the menu's Continue; null for none. */
    suspend fun joinedGameCode(): String? = orNullOnFailure { settingsRepository.joinedGameCode.first() }

    /**
     * The Online seats whose phone has dropped out of or left the online game this phone hosts or joined: the CPU plays them
     * until they're back. Each change is noted in the game's log ([LogNote]).
     */
    val awaySeats: StateFlow<Set<Int>> = combine(hosting.awaySeats, joining.away) { hosted, joined -> hosted + joined }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** The [awaySeats] the game's log last noted. */
    private var notedAway: Set<Int> = emptySet()

    /**
     * Notes in the game's log each seat whose phone has left it, or is back, since [notedAway]: not one no longer online,
     * which the CPU now plays for good (a game that stopped being online).
     */
    private fun noteAway(away: Set<Int>) {
        val game = _game.value
        val noted = notedAway
        notedAway = away
        if (game == null || away == noted) return
        val at = now()
        val notes = (away - noted).sorted().map { LogNote(LogNoteKind.LEFT, it, at, game.log.size) } +
            (noted - away).filter { game.players.getOrNull(it)?.type == PlayerType.ONLINE }.sorted().map { LogNote(LogNoteKind.BACK, it, at, game.log.size) }
        _game.value = game.copy(notes = game.notes + notes)
    }

    /** The lobby's table while this phone hosts, or null while it doesn't. */
    val lobby: StateFlow<List<LobbySeat>?> = hosting.lobby

    /** The join code of the room this phone hosts, once it has one; null while it hosts none. */
    val roomCode: StateFlow<String?> = hosting.code

    /** Why the room this phone tried to host couldn't be opened; null while it's opening or open, or none is. */
    val roomFailure: StateFlow<LinkFailure?> = hosting.failure

    /** Whether this phone, hosting an online game, has lost its own connection: its guests wait for it to come back. */
    val hostOffline: StateFlow<Boolean> = hosting.offline

    /** Where this phone is in a game it joined, or null while it hasn't joined one. */
    val guestState: StateFlow<GuestState?> = joining.guestState

    /** The join code of the online game this phone hosts or joined, for a player who leaves to join it again with; null otherwise. */
    val gameCode: StateFlow<String?> = combine(hosting.code, joining.code) { hosted, joined -> hosted ?: joined }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Whether the computer plays the current player's turn: a CPU player's; and on the host, an Online seat's whose phone
     * is away, or whose turn has run out.
     */
    private fun computerPlays(game: StartedGame): Boolean = game.currentIsComputer || hosting.computerPlaysFor(game)

    /** Whether the form's game has an Online seat: Start then opens the lobby, rather than the board. */
    val setupHasOnlineSeats: Boolean get() = setupForm.setup.value.playerSlots.any { it.type == PlayerType.ONLINE }

    /**
     * Opens a room over [netplay] for the form's game, with its seats at the table: each Online seat open until a guest
     * takes it ([lobby]), by the room's [roomCode]. Until [closeLobby]. This phone's own seat, the first, is under the
     * player's name online ([onlineName]), in the lobby and the games it starts; New Game's first name instead if
     * another of this phone's players has that name.
     */
    fun openLobby(netplay: Netplay, defaultName: (slot: Int) -> String) {
        if (hosting.isOpen) return
        val players = setupForm.playerConfigs(defaultName)
        val online = resolvePlayerName(onlineName(), defaultName(1))
        val clashes = duplicateHumanNameSlots(players.mapIndexed { seat, player -> if (seat == 0) player.copy(name = online) else player }).isNotEmpty()
        val name = if (clashes) players.first().name else online
        hostedName = name
        hosting.open(netplay, name, players.mapIndexed { seat, player -> if (seat == 0) player.copy(name = name) else player })
    }

    /** This phone's own name in the lobby it last opened ([openLobby]). */
    private var hostedName: String? = null

    /** Starts the lobby's game, once every Online seat is taken: false otherwise. Guests see it as it starts. */
    fun startHostedGame(defaultName: (slot: Int) -> String): Boolean {
        val seats = hosting.start() ?: return false
        return startGame(defaultName, seats).also { started -> if (started) _game.value?.let(hosting::send) }
    }

    /** Stops hosting: every guest is told the session is over. */
    fun closeLobby() = hosting.close()

    /** Joins the room under [code] over [netplay] as [name] in [colour] (the host may give another): see [guestState]. */
    fun join(netplay: Netplay, code: String, name: String, colour: PlayerColour?) = joining.join(netplay, code, name, colour)

    /**
     * The player's name online, as typed (blank for the default): the one last joined under ([joinOnline]), or New Game's
     * first seat's until a game is joined. Kept apart from New Game's names, so a player can be one name at home and
     * another with strangers. Read once [GameSetupForm.setupRestored].
     */
    fun onlineName(): String = savedOnlineName ?: setupForm.setup.value.allSlots.first().name

    /** The name last joined under, read with the setup form's choices: null until a game is joined. */
    private var savedOnlineName: String? = null

    /**
     * [join]s the room under [code] as [typedName] ([defaultName] when it's blank), in New Game's first seat's colour, and
     * keeps [typedName] for the join page's next time ([onlineName]).
     */
    fun joinOnline(netplay: Netplay, code: String, typedName: String, defaultName: String) {
        val kept = sanitizePlayerName(typedName).trim()
        savedOnlineName = kept
        // Written even if the page is left at once; one that fails costs the name, not the join. The code is kept for the
        // menu's Continue, until the game ends.
        viewModelScope.launch {
            withContext(NonCancellable) {
                orNullOnFailure { settingsRepository.setOnlineName(kept) }
                orNullOnFailure { settingsRepository.setJoinedGameCode(code) }
            }
        }
        clearJoined()
        join(netplay, code, resolvePlayerName(kept, defaultName), setupForm.setup.value.allSlots.first().colour)
    }

    /** Leaves the game joined, telling its host. */
    fun leaveJoined() = joining.leave()

    /** Forgets a join that's over (refused, failed, lost, or ended), so the player can enter a code again. */
    fun clearJoined() = joining.clear()

    /**
     * The host's latest [game], shown here: the first of each game (the host's Play Again starts another) sets up this
     * phone's achievements for its own seat.
     */
    private fun showGuestGame(game: StartedGame) {
        val shown = _game.value
        val seat = checkNotNull(game.guestSeat)
        val before = shown?.takeIf(game::isSameGameAs)
        if (before == null) {
            playMark = elapsedMillis().takeIf { foreground.value }
            tracker = AchievementTracker(game.players, mySeat = seat)
            record(AchievementEngine.atGameStart(game.players, previousGame = shown?.state, localHour(now()), mySeat = seat, game = game.state))
        } else {
            track(before.state, game.state)
        }
        commit(game.copy(playMillis = before?.playMillis ?: game.playMillis, steps = before?.steps ?: 0))
    }

    init {
        // Straight from where each is kept, not awaySeats, so a seat's leaving is noted before the pause it brings.
        viewModelScope.launch { hosting.awaySeats.collect { noteAway(it + joining.away.value) } }
        viewModelScope.launch { joining.away.collect { noteAway(it + hosting.awaySeats.value) } }
        viewModelScope.launch { paused.collect { if (it) note(LogNoteKind.PAUSED) } }
    }

    /**
     * Leaves the online game this phone hosts or joined, as the game is left: one it hosts keeps its room while it's under
     * way, its guests waiting, for Continue to open again ([NetHosting.leave]); one it joined, its host is told.
     */
    fun leaveOnline() {
        hosting.leave()
        leaveJoined()
    }

    override fun onCleared() = leaveOnline()

    companion object {
        fun factory(container: AppContainer, netplay: Netplay = NoNetplay): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                GameViewModel(
                    settingsRepository = container.settingsRepository,
                    savedGame = container.inProgressGameRepository,
                    records = container.gameRecordRepository,
                    achievements = container.achievementUnlocker,
                    isDebugBuild = container.buildInfo.isDebug,
                    savedStyles = container.savedStyles,
                    random = container.diceRandom,
                    syncRequests = container.syncRequests,
                    netplay = netplay,
                )
            }
        }

        /** The guided game's: [script] played, nothing kept. */
        fun tutorialFactory(container: AppContainer, script: TutorialScript = TutorialScript.CLASSIC): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                GameViewModel(
                    settingsRepository = container.settingsRepository,
                    savedGame = container.inProgressGameRepository,
                    records = container.gameRecordRepository,
                    tutorial = script,
                    savedStyles = container.savedStyles,
                )
            }
        }
    }
}

/** Milliseconds from a fixed, unspecified start that the wall clock's changes don't move: for measuring play time. */
private fun monotonicMillis(): () -> Long {
    val start = TimeSource.Monotonic.markNow()
    return { start.elapsedNow().inWholeMilliseconds }
}

/**
 * The game [setup] starts for [players], stopping at the first winner where [stopAtFirstWinner]: its chances drawn from
 * [seed], started at [startedAtEpochMillis], with [id].
 */
internal fun newGame(
    setup: GameSetupState,
    players: List<PlayerConfig>,
    stopAtFirstWinner: Boolean,
    seed: Long = 0,
    startedAtEpochMillis: Long = 0,
    id: String? = null,
): StartedGame {
    val mode = setup.gameMode
    return StartedGame(
        mode = mode,
        players = players,
        state = GameState.new(
            mode,
            players.size,
            rules = mode.rules.forPlayers(players.size).copy(
                stopAtFirstWinner = stopAtFirstWinner,
                teams = setup.teams,
                partnerCaptures = setup.partnerCaptures,
                rollForPartners = setup.rollForPartners,
            ).withHouseRules(setup.playedHouseRules).withPawns(setup.playedPawns),
            seed = seed,
        ),
        startedAtEpochMillis = startedAtEpochMillis,
        id = id,
    )
}

/** The [seats] of the game started at [gameStartedAt] whose winner topped its board ([newTopScoreSeats]). */
data class NewTopScore(val gameStartedAt: Long, val seats: Set<Int>)
