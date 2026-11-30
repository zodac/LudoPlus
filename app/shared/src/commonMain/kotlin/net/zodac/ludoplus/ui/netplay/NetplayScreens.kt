package net.zodac.ludoplus.ui.netplay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.zodac.ludoplus.model.BoardGeometry
import net.zodac.ludoplus.netplay.GuestState
import net.zodac.ludoplus.netplay.JoinCode
import net.zodac.ludoplus.netplay.LobbySeat
import net.zodac.ludoplus.netplay.LocalNetplay
import net.zodac.ludoplus.netplay.RefusedReason
import net.zodac.ludoplus.netplay.SeatKind
import net.zodac.ludoplus.resources.Res
import net.zodac.ludoplus.resources.common_default_player_name
import net.zodac.ludoplus.resources.netplay_code
import net.zodac.ludoplus.resources.netplay_code_field
import net.zodac.ludoplus.resources.netplay_cpu_seat
import net.zodac.ludoplus.resources.netplay_ended
import net.zodac.ludoplus.resources.netplay_host_hint
import net.zodac.ludoplus.resources.netplay_join_action
import net.zodac.ludoplus.resources.netplay_join_title
import net.zodac.ludoplus.resources.netplay_joining
import net.zodac.ludoplus.resources.netplay_lobby_title
import net.zodac.ludoplus.resources.netplay_lost
import net.zodac.ludoplus.resources.netplay_open_seat
import net.zodac.ludoplus.resources.netplay_opening
import net.zodac.ludoplus.resources.netplay_refused_full
import net.zodac.ludoplus.resources.netplay_refused_started
import net.zodac.ludoplus.resources.netplay_refused_version
import net.zodac.ludoplus.resources.netplay_seated
import net.zodac.ludoplus.resources.netplay_start
import net.zodac.ludoplus.ui.common.ScreenScaffold
import net.zodac.ludoplus.ui.common.stringResource
import net.zodac.ludoplus.ui.game.GameViewModel
import net.zodac.ludoplus.ui.theme.color

/**
 * The host's lobby, from New Game's Start with an Online seat: a room opened for this phone's game, its join code shown,
 * and the table filling as other phones take its Online seats by that code. Start is enabled once every one is taken;
 * leaving the page closes the lobby. TalkBack hears the code, each seat as one line ("Jo"), and each change to the
 * table as it happens (a polite live region).
 */
@Composable
fun HostLobbyScreen(viewModel: GameViewModel, onStart: () -> Unit, onBack: () -> Unit) {
    val netplay = LocalNetplay.current
    val defaultNames = (1..BoardGeometry.MAX_PLAYERS).map { stringResource(Res.string.common_default_player_name, it) }
    val defaultName: (Int) -> String = { defaultNames[it - 1] }
    LaunchedEffect(netplay) {
        val hostName = viewModel.setupForm.playerConfigs(defaultName).first().name
        viewModel.openLobby(netplay, hostName, defaultName)
    }
    val seats by viewModel.lobby.collectAsStateWithLifecycle()
    val code by viewModel.roomCode.collectAsStateWithLifecycle()
    ScreenScaffold(title = stringResource(Res.string.netplay_lobby_title), onBack = {
        viewModel.closeLobby()
        onBack()
    }, scrollable = true) {
        Text(stringResource(Res.string.netplay_host_hint), style = MaterialTheme.typography.bodyLarge)
        Text(
            text = code?.let { stringResource(Res.string.netplay_code, it) } ?: stringResource(Res.string.netplay_opening),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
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
 * Joining a game another phone hosts, from New Game: a field for its code ([JoinCode.normalise]d as it's typed) and
 * Join, enabled once the code is whole; then where joining has got to (seated and waiting for its host to start,
 * refused, or the host gone), until the game starts, when [onPlaying] takes this phone to the board. The player joins
 * under [name] in [colour]: New Game's first seat's. Leaving the page leaves the game. TalkBack hears the field by its
 * label ("Game code"), Join as a button, and each change of state as it happens.
 */
@Composable
fun JoinScreen(viewModel: GameViewModel, onPlaying: () -> Unit, onBack: () -> Unit) {
    val netplay = LocalNetplay.current
    val defaultName = stringResource(Res.string.common_default_player_name, 1)
    var code by rememberSaveable { mutableStateOf("") }
    val state by viewModel.guestState.collectAsStateWithLifecycle()
    LaunchedEffect(state) { if (state is GuestState.Playing) onPlaying() }
    ScreenScaffold(title = stringResource(Res.string.netplay_join_title), onBack = {
        viewModel.leaveJoined()
        onBack()
    }, scrollable = true) {
        val now = state
        if (now == null) {
            OutlinedTextField(
                value = code,
                onValueChange = { code = JoinCode.normalise(it) },
                label = { Text(stringResource(Res.string.netplay_code_field)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val first = viewModel.setupForm.setup.value.playerSlots.firstOrNull()
                    val name = first?.name?.trim().orEmpty().ifEmpty { defaultName }
                    viewModel.join(netplay, code, name, first?.colour)
                },
                enabled = JoinCode.isValid(code),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Text(stringResource(Res.string.netplay_join_action), style = MaterialTheme.typography.titleMedium)
            }
            return@ScreenScaffold
        }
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
            is GuestState.Playing, is GuestState.Reconnecting -> ""
        }
        Text(status, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (now is GuestState.Seated && now.seats.isNotEmpty()) SeatList(now.seats, mine = now.seat)
    }
}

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
