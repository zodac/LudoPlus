package net.zodac.ludoplus.ui.netplay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.VerbatimTtsAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withAnnotation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import net.zodac.ludoplus.model.BoardGeometry
import net.zodac.ludoplus.model.sanitizePlayerName
import net.zodac.ludoplus.model.takeNameWidth
import net.zodac.ludoplus.netplay.GuestState
import net.zodac.ludoplus.netplay.JoinCode
import net.zodac.ludoplus.netplay.LinkFailure
import net.zodac.ludoplus.netplay.LobbySeat
import net.zodac.ludoplus.netplay.LocalNetplay
import net.zodac.ludoplus.netplay.RefusedReason
import net.zodac.ludoplus.netplay.SeatKind
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.resources.Res
import net.zodac.ludoplus.resources.app_name
import net.zodac.ludoplus.resources.common_default_player_name
import net.zodac.ludoplus.resources.netplay_code_field
import net.zodac.ludoplus.resources.netplay_cpu_seat
import net.zodac.ludoplus.resources.netplay_ended
import net.zodac.ludoplus.resources.netplay_failed_busy
import net.zodac.ludoplus.resources.netplay_failed_host_away
import net.zodac.ludoplus.resources.netplay_failed_no_room
import net.zodac.ludoplus.resources.netplay_failed_offline
import net.zodac.ludoplus.resources.netplay_failed_unverified
import net.zodac.ludoplus.resources.netplay_host_hint
import net.zodac.ludoplus.resources.netplay_join_action
import net.zodac.ludoplus.resources.netplay_join_hint
import net.zodac.ludoplus.resources.netplay_join_title
import net.zodac.ludoplus.resources.netplay_joining
import net.zodac.ludoplus.resources.netplay_lobby_title
import net.zodac.ludoplus.resources.netplay_lost
import net.zodac.ludoplus.resources.netplay_name_field
import net.zodac.ludoplus.resources.netplay_open_seat
import net.zodac.ludoplus.resources.netplay_opening
import net.zodac.ludoplus.resources.netplay_refused_full
import net.zodac.ludoplus.resources.netplay_refused_started
import net.zodac.ludoplus.resources.netplay_refused_version
import net.zodac.ludoplus.resources.netplay_seated
import net.zodac.ludoplus.resources.netplay_share_code
import net.zodac.ludoplus.resources.netplay_share_text
import net.zodac.ludoplus.resources.netplay_share_title
import net.zodac.ludoplus.resources.netplay_start
import net.zodac.ludoplus.resources.netplay_try_again
import net.zodac.ludoplus.ui.common.ScreenScaffold
import net.zodac.ludoplus.ui.common.rewriteInput
import net.zodac.ludoplus.ui.common.stringResource
import net.zodac.ludoplus.ui.game.GameSetupForm
import net.zodac.ludoplus.ui.game.GameViewModel
import net.zodac.ludoplus.ui.icons.Symbols
import net.zodac.ludoplus.ui.theme.color

/**
 * The host's lobby, from New Game's Start with an Online seat: a room opened for this phone's game, its join code shown
 * large with Share Code (the platform's share sheet), and the table filling as other phones take its Online seats by
 * that code, this phone's own seat under the player's name online ([GameViewModel.openLobby]). Start is enabled once
 * every one is taken; leaving the page closes the lobby. A room that can't be opened
 * says why, with Try Again. TalkBack hears the code as its characters one by one, each seat as one line
 * ("Jo"), and each change (the code arriving, a failure, the table) as it happens (polite live regions).
 */
@Composable
fun HostLobbyScreen(viewModel: GameViewModel, onStart: () -> Unit, onBack: () -> Unit) {
    val netplay = LocalNetplay.current
    val platform = LocalPlatformServices.current
    val defaultNames = (1..BoardGeometry.MAX_PLAYERS).map { stringResource(Res.string.common_default_player_name, it) }
    val defaultName: (Int) -> String = { defaultNames[it - 1] }
    val open = { viewModel.openLobby(netplay, defaultName) }
    LaunchedEffect(netplay) { open() }
    val seats by viewModel.lobby.collectAsStateWithLifecycle()
    val code by viewModel.roomCode.collectAsStateWithLifecycle()
    val failure by viewModel.roomFailure.collectAsStateWithLifecycle()
    val shareTitle = stringResource(Res.string.netplay_share_title)
    val appName = stringResource(Res.string.app_name)
    val shareText = code?.let { stringResource(Res.string.netplay_share_text, appName, it) }
    ScreenScaffold(title = stringResource(Res.string.netplay_lobby_title), onBack = {
        viewModel.closeLobby()
        onBack()
    }, scrollable = true) {
        Text(stringResource(Res.string.netplay_host_hint), style = MaterialTheme.typography.bodyLarge)
        val failed = failure
        val shown = code
        when {
            failed != null -> {
                FailureText(failed)
                Button(
                    onClick = {
                        viewModel.closeLobby()
                        open()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Text(stringResource(Res.string.netplay_try_again), style = MaterialTheme.typography.titleMedium)
                }
                return@ScreenScaffold
            }
            shown == null -> Text(
                stringResource(Res.string.netplay_opening),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            else -> {
                RoomCode(shown)
                OutlinedButton(
                    onClick = { shareText?.let { platform.shareText(it, shareTitle) } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Symbols.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.netplay_share_code))
                }
            }
        }
        val table = seats ?: return@ScreenScaffold
        SeatList(table)
        Button(
            onClick = { if (viewModel.startHostedGame(defaultName)) onStart() },
            enabled = table.none { it.open },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(stringResource(Res.string.netplay_start), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/**
 * Joining a game another phone hosts, from New Game: a field for its code ([JoinCode.normalise]d as it's typed), one for
 * the player's name online, and Join, enabled once the code is whole, under words asking for it; then where joining has
 * got to (seated and waiting for its host to start, refused, never linked, or the host gone), until the game starts, when
 * [onPlaying] takes this phone to the board. A join that's over brings the fields back, as they were, to try again. The
 * name is the one last joined under ([GameViewModel.onlineName]), kept apart from New Game's; blank, it's "Player 1".
 * The colour is New Game's first seat's. Leaving the page leaves the game. TalkBack hears each field by its label ("Game
 * code", "Your online display name"), Join as a button, and each change of state as it happens. With [rejoin] (the menu's
 * Continue), it joins at once the game this phone last joined ([GameViewModel.joinedGameCode]), under the name last
 * joined under, to take its seat back: its code in the field, should that join be over.
 */
@Composable
fun JoinScreen(viewModel: GameViewModel, onPlaying: () -> Unit, onBack: () -> Unit, rejoin: Boolean = false) {
    val netplay = LocalNetplay.current
    val defaultName = stringResource(Res.string.common_default_player_name, 1)
    val codeState = rememberTextFieldState()
    val code = codeState.text.toString()
    val nameState = rememberTextFieldState()
    // The saved name is put in the field once, when read: a name typed since (kept over a rotation) isn't overwritten by it.
    var nameLoaded by rememberSaveable { mutableStateOf(false) }
    var rejoined by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        viewModel.setupForm.setupRestored.first { it }
        if (!nameLoaded) {
            nameState.setTextAndPlaceCursorAtEnd(viewModel.onlineName())
            nameLoaded = true
        }
        if (rejoin && !rejoined) {
            rejoined = true
            viewModel.joinedGameCode()?.let { joined ->
                codeState.setTextAndPlaceCursorAtEnd(joined)
                viewModel.joinOnline(netplay, joined, nameState.text.toString(), defaultName)
            }
        }
    }
    val state by viewModel.guestState.collectAsStateWithLifecycle()
    LaunchedEffect(state) { if (state is GuestState.Playing) onPlaying() }
    ScreenScaffold(title = stringResource(Res.string.netplay_join_title), onBack = {
        viewModel.leaveJoined()
        onBack()
    }, scrollable = true) {
        val now = state
        when (now) {
            null -> Unit
            is GuestState.Failed -> FailureText(now.failure)
            else -> {
                val status = when (now) {
                    GuestState.Joining -> stringResource(Res.string.netplay_joining)
                    is GuestState.Seated -> stringResource(Res.string.netplay_seated)
                    is GuestState.Refused -> when (now.reason) {
                        RefusedReason.FULL -> stringResource(Res.string.netplay_refused_full)
                        RefusedReason.STARTED -> stringResource(Res.string.netplay_refused_started)
                        RefusedReason.VERSION -> stringResource(Res.string.netplay_refused_version)
                    }
                    GuestState.Lost -> stringResource(Res.string.netplay_lost)
                    GuestState.Ended -> stringResource(Res.string.netplay_ended)
                    // On the board by then.
                    is GuestState.Playing, is GuestState.Reconnecting, is GuestState.Failed -> ""
                }
                Text(status, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        if (now is GuestState.Seated && now.seats.isNotEmpty()) SeatList(now.seats, mine = now.seat)
        val over = now == null || now is GuestState.Failed || now is GuestState.Refused || now == GuestState.Lost || now == GuestState.Ended
        if (!over) return@ScreenScaffold
        Text(stringResource(Res.string.netplay_join_hint), style = MaterialTheme.typography.bodyLarge)
        OutlinedTextField(
            state = codeState,
            inputTransformation = JoinCodeInput,
            label = { Text(stringResource(Res.string.netplay_code_field)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = nameState,
            inputTransformation = OnlineNameInput,
            label = { Text(stringResource(Res.string.netplay_name_field)) },
            placeholder = { Text(defaultName) },
            enabled = nameLoaded,
            lineLimits = TextFieldLineLimits.SingleLine,
            // Content: a name typed in a right-to-left script runs and aligns that way, whatever the app's own language.
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { viewModel.joinOnline(netplay, code, nameState.text.toString(), defaultName) },
            enabled = JoinCode.isValid(code) && nameLoaded,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(stringResource(Res.string.netplay_join_action), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** What's typed for a join code, as [JoinCode.normalise] has it. */
private val JoinCodeInput = rewriteInput(JoinCode::normalise)

/** What's typed for an online name, held to a name's characters and the most a name takes at a full table, as New Game's are. */
private val OnlineNameInput = rewriteInput { sanitizePlayerName(it).takeNameWidth(GameSetupForm.NAME_CAP) }

/**
 * A room's join code, large, under the lobby's words asking for it to be shared: TalkBack hears its characters one by
 * one (a verbatim TTS annotation, so "B2" isn't "bee two" run together, nor a word), announced as it arrives.
 */
@Composable
private fun RoomCode(code: String) {
    Column(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            buildAnnotatedString { withAnnotation(VerbatimTtsAnnotation(code)) { append(code) } },
            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = CODE_LETTER_SPACING),
            textAlign = TextAlign.Center,
        )
    }
}

/** Why a game couldn't be joined or hosted, said plainly, and announced as it appears. */
@Composable
private fun FailureText(failure: LinkFailure) {
    val message = when (failure) {
        LinkFailure.NO_ROOM -> stringResource(Res.string.netplay_failed_no_room)
        LinkFailure.HOST_AWAY -> stringResource(Res.string.netplay_failed_host_away)
        LinkFailure.OFFLINE -> stringResource(Res.string.netplay_failed_offline)
        LinkFailure.BUSY -> stringResource(Res.string.netplay_failed_busy)
        LinkFailure.UNVERIFIED -> stringResource(Res.string.netplay_failed_unverified)
    }
    Text(
        message,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** The room code's spacing between characters: wide enough to tell each apart, as a code read aloud is. */
private val CODE_LETTER_SPACING = 6.sp

/** The table, a row a seat: its colour, and its player's name, "CPU" after the computer's, or an open seat's wait. */
@Composable
private fun SeatList(seats: List<LobbySeat>, mine: Int? = null) {
    val openSeat = stringResource(Res.string.netplay_open_seat)
    Card(modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            seats.forEachIndexed { index, seat ->
                if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                val name = seat.name ?: openSeat
                val label = if (seat.kind == SeatKind.CPU) stringResource(Res.string.netplay_cpu_seat, name) else name
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp)
                        .clearAndSetSemantics { contentDescription = label },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(16.dp).background(seat.colour.color, CircleShape))
                    Text(
                        label,
                        style = if (index == mine) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                        color = if (seat.open) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
