package net.zodac.ludoplus.ui.achievements

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.style.TextDecoration
import net.zodac.ludoplus.resources.achievements_missing_modes_action
import net.zodac.ludoplus.resources.achievements_missing_modes_message
import net.zodac.ludoplus.resources.achievements_missing_modes_tooltip
import net.zodac.ludoplus.resources.achievements_mode_finished
import net.zodac.ludoplus.resources.common_ok
import net.zodac.ludoplus.model.GameMode
import net.zodac.ludoplus.ui.common.LudoPlusDialog
import net.zodac.ludoplus.ui.common.accessibleCombinedClickable
import net.zodac.ludoplus.resources.achievements_online_action
import net.zodac.ludoplus.online.LocalGameServices
import net.zodac.ludoplus.online.GameServicesState
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.Image
import net.zodac.ludoplus.resources.achievements_styles_unlocked_named
import net.zodac.ludoplus.resources.achievements_mode_quoted
import net.zodac.ludoplus.resources.achievements_mode_show_action
import net.zodac.ludoplus.resources.achievements_mode_tooltip_only
import net.zodac.ludoplus.resources.achievements_reward_show_action
import net.zodac.ludoplus.resources.achievements_reward_locked
import net.zodac.ludoplus.resources.achievements_reward_unlocked
import androidx.compose.foundation.clickable
import net.zodac.ludoplus.ui.common.FilterSwitch
import net.zodac.ludoplus.ui.common.pluralStringResource
import net.zodac.ludoplus.ui.common.rememberAppTooltipState
import net.zodac.ludoplus.ui.common.AppTooltip
import net.zodac.ludoplus.ui.common.spokenList
import net.zodac.ludoplus.ui.style.description
import net.zodac.ludoplus.game.style.unlocksStyle
import net.zodac.ludoplus.game.style.styleRewards
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.zodac.ludoplus.model.Achievement
import net.zodac.ludoplus.model.AchievementCategory
import net.zodac.ludoplus.model.AchievementVisibility
import net.zodac.ludoplus.navigation.AchievementScrollRequests
import net.zodac.ludoplus.platform.LocalPlatformServices
import net.zodac.ludoplus.resources.Res
import net.zodac.ludoplus.resources.achievements_all_unlocked
import net.zodac.ludoplus.resources.achievements_category_count
import net.zodac.ludoplus.resources.achievements_earned_count
import net.zodac.ludoplus.resources.achievements_earned_count_short
import net.zodac.ludoplus.resources.achievements_earned_percent
import net.zodac.ludoplus.resources.achievements_hidden_description
import net.zodac.ludoplus.resources.achievements_next_category_cd
import net.zodac.ludoplus.resources.achievements_previous_category_cd
import net.zodac.ludoplus.resources.achievements_progress
import net.zodac.ludoplus.resources.achievements_title
import net.zodac.ludoplus.resources.achievements_unearned_only
import net.zodac.ludoplus.resources.achievements_unlocked_at
import net.zodac.ludoplus.resources.filter_all
import net.zodac.ludoplus.ui.common.BACK_ARROW_OUTSET
import net.zodac.ludoplus.ui.common.FittedCountText
import net.zodac.ludoplus.ui.common.HoldPageCover
import net.zodac.ludoplus.ui.common.LazyListScrollbar
import net.zodac.ludoplus.ui.common.LocalLandscapePage
import net.zodac.ludoplus.ui.common.LocalReduceMotion
import net.zodac.ludoplus.ui.common.ScreenScaffold
import net.zodac.ludoplus.ui.common.ShrinkThenWrapText
import net.zodac.ludoplus.ui.common.UpDownButtons
import net.zodac.ludoplus.ui.common.WholeWordsText
import net.zodac.ludoplus.ui.common.categoryHeaderStyle
import net.zodac.ludoplus.ui.common.delayWhileResumed
import net.zodac.ludoplus.ui.common.grouped
import net.zodac.ludoplus.ui.common.isLargeFont
import net.zodac.ludoplus.ui.common.percentOf
import net.zodac.ludoplus.ui.common.rememberFilterSwitchState
import net.zodac.ludoplus.ui.common.smoothScrollToItem
import net.zodac.ludoplus.ui.common.stringResource
import net.zodac.ludoplus.ui.common.timestamp
import net.zodac.ludoplus.ui.common.tooltipMarkup
import net.zodac.ludoplus.ui.theme.GoldAccent

// contentType tags, so hiddenUnderPinnedHeader can tell a category header from a row by the list's
// own layout info rather than by parsing keys.
private const val HEADER_CONTENT_TYPE = "header"
private const val ROW_CONTENT_TYPE = "achievement"
private const val TAIL_CONTENT_TYPE = "tail"

/** How long a row scrolled to from [AchievementScrollRequests] stays flashed gold before fading
 * back to its normal colour - long enough to register as "here it is", short enough to still read
 * as a flash rather than a new steady state. */
private const val ROW_FLASH_HOLD_MILLIS = 900L
private const val ROW_FLASH_TRANSITION_MILLIS = 400

/** Achievements to a row on a landscape page. */
private const val LANDSCAPE_COLUMNS = 2

/** How many list items a group's [count] achievements take, [columns] to a row. */
private fun rowCount(count: Int, columns: Int): Int = (count + columns - 1) / columns

/** The list's key for a header - see [indexOfKey]. */
private fun headerKey(category: AchievementCategory): String = "group-${category.name}"

/** The flat `LazyColumn` index of the achievement with [achievementId], mirroring exactly how the
 * list itself is built below - one header item per group, then its rows of [columns] - or null if it isn't in
 * [groups] at all (one the Unearned switch hides, say). */
private fun flatIndexOf(groups: List<AchievementGroup>, achievementId: String, columns: Int): Int? {
    var index = 0
    for (group in groups) {
        index++ // the group's own sticky header
        val itemIndex = group.items.indexOfFirst { it.achievement.id == achievementId }
        if (itemIndex != -1) return index + itemIndex / columns
        index += rowCount(group.items.size, columns)
    }
    return null
}

/**
 * The flat index of the list item with [key] - a header's ([headerKey]), or a row's, which is its first achievement's id - in
 * the list laid out [columns] to a row, or the row holding that achievement where it's laid out with another number. Null if
 * it isn't in [groups].
 */
private fun indexOfKey(groups: List<AchievementGroup>, key: Any?, columns: Int): Int? {
    var index = 0
    for (group in groups) {
        if (key == headerKey(group.category)) return index
        index += 1 + rowCount(group.items.size, columns)
    }
    return (key as? String)?.let { flatIndexOf(groups, it, columns) }
}

/**
 * Where the list stays put when the filter is flipped: [anchorId] if [shown] still has it, or else the achievement in
 * [shown] nearest to it in the full list [all] (the later one when two are as near). Null if [shown] is empty.
 */
internal fun nearestShownAchievementId(all: List<AchievementGroup>, shown: List<AchievementGroup>, anchorId: String): String? {
    val ids = all.flatMap { group -> group.items.map { it.achievement.id } }
    val shownIds = shown.flatMap { group -> group.items.map { it.achievement.id } }.toSet()
    val anchor = ids.indexOf(anchorId)
    if (anchor == -1) return shownIds.firstOrNull()
    return ids.withIndex().filter { it.value in shownIds }.minWithOrNull(compareBy({ abs(it.index - anchor) }, { -it.index }))?.value
}

/** A rough stand-in for an achievement row's real height, close enough to centre a long press's
 * target without ever needing to actually measure it first. An earlier version scrolled the item
 * to the top of the viewport, measured its real height once that landed, then scrolled again to
 * correct - which reads as two separate movements, sometimes in opposite directions (overshooting
 * past centre on the way to the top, then correcting back). A single scroll straight to an
 * estimated position is one continuous motion instead; being off by a few dp against the row's
 * actual height doesn't undermine "roughly centred" the way a visible direction reversal
 * undermines "smooth". Sized for a typical unlocked row (icon, title, description, "Earned at");
 * a locked row with a progress bar instead is a little taller, but not by enough to matter here. */
private val ESTIMATED_ROW_HEIGHT_DP = 88.dp

/** How far into the page's margin the list's scrollbar sits, past the cards' edge. */
private val LIST_SCROLLBAR_OFFSET = 12.dp

/** The pinned category header's height (48dp arrows plus card padding), until it's measured. */
private val ESTIMATED_HEADER_HEIGHT_DP = 56.dp

/** The gap between the list's items. */
private val LIST_SPACING = 8.dp

/** The `scrollOffset` to pass to `animateScrollToItem`/`scrollToItem` so the item lands roughly
 * centred rather than pinned to the very top. That parameter's sign is the opposite of what it
 * looks like it should be: positive scrolls the item *further towards/off the top* (it's "how far
 * forward the list has scrolled past this item resting at the top"), so pulling it down into the
 * middle of the viewport needs a negative value - hence the minus sign below, and the magnitude is
 * clamped non-negative first only so this can't ever come out positive by accident. */
private fun LazyListState.centeredScrollOffset(estimatedItemHeightPx: Int): Int {
    val viewportHeight = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
    return -((viewportHeight - estimatedItemHeightPx) / 2).coerceAtLeast(0)
}

/**
 * Where the list was last scrolled to. Leaving this screen pops it off the back stack, which
 * discards both its ViewModel and anything `rememberSaveable`d, so the position has to live
 * somewhere longer-lived to still be there on the way back in. In memory only: it survives
 * navigating away and back for as long as the app process does, not an app restart.
 */
private object AchievementsScrollMemory {
    // By the key of the first item showing, not its index: the list has two achievements to a row in landscape, so the same
    // place has another index after a turn of the device.
    var firstVisibleItemKey: Any? = null
    var firstVisibleItemScrollOffset = 0
}

/** Forgets the remembered place, so the list opens at the top - tests start from there. */
fun resetAchievementsScrollMemory() {
    AchievementsScrollMemory.firstVisibleItemKey = null
    AchievementsScrollMemory.firstVisibleItemScrollOffset = 0
}

/**
 * Every achievement the app tracks, in one list - grouped by theme and, within a theme,
 * easiest-first, exactly as the catalogue declares them. An unlocked achievement stays in its
 * ladder rather than jumping to a separate section; it's just highlighted (its own icon in place
 * of the generic question mark every locked row shows, plus a raised card) so what's already been
 * earned is still obvious at a glance. See [icon] (`AchievementIcons.kt`) for the per-achievement
 * mapping.
 *
 * `Achievement.visibility` gates how much of a locked row is shown: a hidden one appears, title
 * and all, but its description reads "???" until it's earned.
 *
 * Achievements are per device - there is no per-player breakdown here because there is no
 * per-player record. Each row is one item to TalkBack: its title, description, and when it was
 * earned or how far along it is.
 *
 * Debug builds only: tapping the unlocked-count banner [AchievementsViewModel.SUPERUSER_TAP_TARGET]
 * times enters superuser mode, letting a long press on any row force it locked/unlocked
 * ([AchievementsViewModel.onSuperuserLongPressTick]) and a long press on the banner itself unlock
 * everything still locked, or - once nothing is - relock everything in one go
 * ([AchievementsViewModel.onBannerLongPress]). The banner shows no ripple or other hint that it
 * reacts to a tap or a long press at all - this is meant to stay a hidden tester's shortcut, not
 * something a player stumbles onto by noticing the row reacts to touch.
 */
@Composable
fun AchievementsScreen(
    viewModel: AchievementsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val superuserModeActive by viewModel.superuserModeActive.collectAsStateWithLifecycle()
    val gameServices = LocalGameServices.current
    val onlineAchievements = gameServices.state.collectAsStateWithLifecycle().value is GameServicesState.SignedIn && gameServices.canShowAchievementsUi
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The list's own scrolls jump rather than glide: Compose's animations only follow the system's setting, not the app's Off.
    val reduceMotion = LocalReduceMotion.current

    val platform = LocalPlatformServices.current
    LaunchedEffect(viewModel) {
        viewModel.toastMessages.collect { message -> platform.showTransientMessage(message) }
    }

    // Restored only once the real list has loaded: uiState starts out empty, and a LazyColumn that
    // first lays out with nothing in it clamps any requested position straight back to the top.
    // Saved on the way out only once restored, so leaving before the load finishes doesn't wipe
    // the remembered position with that momentary top-of-list one. Sits out entirely if a scroll
    // request (see below) is already waiting - that's about to move the list somewhere specific,
    // and restoring the old position first would just be a flash of the wrong place before it did.
    val listState = rememberLazyListState()
    // Achievements to a row: LANDSCAPE_COLUMNS on a landscape page, one otherwise. Set by the page below, which knows its shape.
    var columns by remember { mutableIntStateOf(1) }
    // Kept across restarts, on this device only (SettingsRepository.lockedOnlyAchievements).
    val savedLockedOnly = viewModel.lockedOnly.collectAsStateWithLifecycle().value ?: false
    // Left off the page once everything is unlocked; see rememberFilterSwitchState.
    val filterSwitch = rememberFilterSwitchState(allUnlocked = if (state.isLoaded) state.groups.all { group -> group.items.all { it.unlockedAt != null } } else null, filterOn = savedLockedOnly)
    val onlyLocked = filterSwitch.applied(savedLockedOnly)
    val groups = remember(state.groups, onlyLocked) {
        if (!onlyLocked) {
            state.groups
        } else {
            state.groups.map { group -> group.copy(items = group.items.filter { it.unlockedAt == null }) }.filter { it.items.isNotEmpty() }
        }
    }
    val fullGroups = state.groups
    val scope = rememberCoroutineScope()
    val currentGroups by rememberUpdatedState(groups)
    var restoredScroll by remember { mutableStateOf(false) }
    // What was at the top when the filter was flipped - a header (its group's top was showing) or else the first row - and its
    // scroll offset, for keeping the list where it was once the filter has applied.
    var filterAnchor by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val headerEstimatePx = with(LocalDensity.current) { ESTIMATED_HEADER_HEIGHT_DP.roundToPx() }
    val listSpacingPx = with(LocalDensity.current) { LIST_SPACING.roundToPx() }
    LaunchedEffect(onlyLocked) {
        val (anchorKey, offset) = filterAnchor ?: return@LaunchedEffect
        filterAnchor = null
        val anchorGroup = fullGroups.firstOrNull { headerKey(it.category) == anchorKey }
        if (anchorGroup != null) {
            // A group's top stays its top, while the filter leaves the group anything to show.
            indexOfKey(currentGroups, anchorKey, columns)?.let { index -> return@LaunchedEffect listState.scrollToItem(index, offset) }
        }
        val anchorId = anchorGroup?.items?.first()?.achievement?.id ?: anchorKey
        val target = nearestShownAchievementId(fullGroups, currentGroups, anchorId) ?: return@LaunchedEffect
        val index = flatIndexOf(currentGroups, target, columns) ?: return@LaunchedEffect
        val targetGroup = currentGroups.first { group -> group.items.any { it.achievement.id == target } }
        val headerIndex = indexOfKey(currentGroups, headerKey(targetGroup.category), columns)
        when {
            target == anchorId && anchorGroup == null -> listState.scrollToItem(index, offset)
            // Its group's first row: the group's top, header and all.
            headerIndex == index - 1 -> listState.scrollToItem(headerIndex, 0)
            // Any other row lands just under the pinned header, not behind it.
            else -> {
                val headerPx = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.contentType == HEADER_CONTENT_TYPE }?.size ?: headerEstimatePx
                listState.scrollToItem(index, -(headerPx + listSpacingPx))
            }
        }
    }
    val listLoaded = state.isLoaded
    LaunchedEffect(listLoaded) {
        if (listLoaded && !restoredScroll) {
            if (AchievementScrollRequests.pending() == null) {
                indexOfKey(groups, AchievementsScrollMemory.firstVisibleItemKey, columns)?.let { index ->
                    listState.scrollToItem(index, AchievementsScrollMemory.firstVisibleItemScrollOffset)
                }
            }
            restoredScroll = true
        }
    }

    // A banner long-pressed elsewhere in the app (see AchievementBannerHost) asks to have its row
    // scrolled to and flashed here - covers both arriving fresh (this screen wasn't even open yet)
    // and a request landing while it already is, since this keeps collecting for as long as the
    // screen is composed either way. Only animates the scroll for the second case - see
    // AchievementScrollRequest.animate.
    var highlightedAchievementId by remember { mutableStateOf<String?>(null) }
    val estimatedRowHeightPx = with(LocalDensity.current) { ESTIMATED_ROW_HEIGHT_DP.roundToPx() }
    LaunchedEffect(Unit) {
        AchievementScrollRequests.requests.collect { request ->
            snapshotFlow { state }.first { it.isLoaded }
            // The groups below are those of the composition that drew the loaded state, a frame later than the state itself.
            withFrameNanos { }
            // The filtered groups are what its index is counted in; an unlocked row isn't in them while only the locked are shown.
            val flatIndex = flatIndexOf(currentGroups, request.achievementId, columns)
            if (flatIndex != null) {
                // On a fresh navigation, the list hasn't necessarily had its first layout pass
                // yet by the time its data has loaded - centredScrollOffset needs a real
                // viewport size to work with, or it reads as 0 and the row lands pinned to the
                // top instead of centred.
                snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
                val centeredOffset = listState.centeredScrollOffset(estimatedRowHeightPx)
                if (request.animate && !reduceMotion) {
                    listState.animateScrollToItem(flatIndex, centeredOffset)
                } else {
                    listState.scrollToItem(flatIndex, centeredOffset)
                }
                // The offset above assumed an average row; this one's own height (a progress row has its bar) is known once it's laid out.
                withFrameNanos { }
                listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == flatIndex }?.let { row ->
                    val viewport = listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset
                    val error = row.offset - (viewport - row.size) / 2
                    if (error != 0) listState.scrollBy(error.toFloat())
                }
                highlightedAchievementId = request.achievementId
                // Taken before the flash's hold, not after: leaving the screen part-way through it mustn't leave the request to replay on the next visit.
                AchievementScrollRequests.consumePending()
                lifecycle.delayWhileResumed(ROW_FLASH_HOLD_MILLIS)
                if (highlightedAchievementId == request.achievementId) highlightedAchievementId = null
            } else {
                AchievementScrollRequests.consumePending()
            }
        }
    }

    DisposableEffect(listState) {
        onDispose {
            if (restoredScroll) {
                // The item at firstVisibleItemIndex, which its scroll offset is measured from - not the first in
                // visibleItemsInfo, which is the pinned header once its group's own header has scrolled off.
                val firstIndex = listState.firstVisibleItemIndex
                AchievementsScrollMemory.firstVisibleItemKey = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == firstIndex }?.key
                AchievementsScrollMemory.firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset
            }
        }
    }

    // Room after the last row so it can scroll up to rest directly under the pinned header (and so a
    // banner long press can centre the rows at the bottom, instead of leaving them clamped at the
    // list's end, under the unlock banner). Sized as viewport - pinned header - last row - the list's
    // gap before this item, with the header and row measured once seen; their estimates only cover
    // the first frames.
    var tailSpacePx by remember { mutableIntStateOf(0) }
    LaunchedEffect(listState) {
        var headerPx = headerEstimatePx
        var lastRowPx = estimatedRowHeightPx
        snapshotFlow { listState.layoutInfo }.collect { info ->
            info.visibleItemsInfo.firstOrNull { it.contentType == HEADER_CONTENT_TYPE }?.let { headerPx = it.size }
            info.visibleItemsInfo.lastOrNull { it.contentType == ROW_CONTENT_TYPE }
                ?.takeIf { it.index == info.totalItemsCount - 2 }?.let { lastRowPx = it.size }
            tailSpacePx = (info.viewportSize.height - headerPx - lastRowPx - listSpacingPx).coerceAtLeast(0)
        }
    }

    // The unlocked count, and the switch to show only what's still locked: a row of their own over the list, or [compact] in the
    // app bar either side of the title on a landscape page, where the list wants the height.
    val unlockedCount = @Composable { countModifier: Modifier, compact: Boolean ->
        // No ripple, and no other visual change on tap or long press: this is the hidden entry
        // point into superuser mode (see the class doc above), and a ripple here would be an open
        // invitation to find out what tapping it does. A tap counts toward arming superuser mode; once
        // it's armed, a long press unlocks every remaining achievement, and the long press after
        // that relocks everything - see onBannerLongPress's doc comment. No haptic feedback on long
        // press either: a buzz would tip off that something's there.

        //
        // While signed in it's a real button instead, with the service's mark after the count: a tap opens the service's
        // achievements, and still counts toward arming superuser mode.
        Card(
            modifier = if (onlineAchievements) {
                countModifier
                    // The card's own clip is inside this modifier, so without one here the ripple would square off its corners.
                    .clip(CardDefaults.shape)
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = stringResource(Res.string.achievements_online_action, gameServices.serviceName),
                        // Only once armed: a long-press action would otherwise be announced that does nothing.
                        onLongClick = if (superuserModeActive) viewModel::onBannerLongPress else null,
                        hapticFeedbackEnabled = false,
                        onClick = {
                            viewModel.onUnlockedCountTapped()
                            gameServices.showAchievementsUi()
                        },
                    )
            } else {
                // Raw gestures, not combinedClickable: that would tell TalkBack this is a button with a
                // long-press action, announcing a control that (to anyone not in on it) does nothing.
                countModifier.pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { viewModel.onUnlockedCountTapped() },
                        onLongPress = { viewModel.onBannerLongPress() },
                    )
                }
            },
        ) {
            val countText = @Composable { textModifier: Modifier ->
                FittedCountText(
                    full = stringResource(Res.string.achievements_earned_count, state.unlockedCount, state.totalCount),
                    short = stringResource(Res.string.achievements_earned_count_short, state.unlockedCount, state.totalCount),
                    percent = stringResource(Res.string.achievements_earned_percent, percentOf(state.unlockedCount, state.totalCount)),
                    style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                    modifier = textModifier,
                )
            }
            val verticalPadding = if (compact) 4.dp else 12.dp
            val width = if (compact) Modifier else Modifier.fillMaxWidth()
            val onlineIcon = if (onlineAchievements) gameServices.serviceIcon() else null
            if (onlineIcon == null) {
                countText(Modifier.padding(horizontal = COUNT_SIDE_PADDING, vertical = verticalPadding).then(width))
            } else {
                CountWithMark(
                    count = { countText(Modifier) },
                    mark = { Image(painter = onlineIcon, contentDescription = null, modifier = Modifier.size(if (compact) ONLINE_ICON_SIZE_COMPACT else ONLINE_ICON_SIZE)) },
                    modifier = Modifier.padding(vertical = verticalPadding).then(width),
                )
            }
        }
    }
    val lockedOnlySwitch = @Composable {
        FilterSwitch(
            onlyLocked,
            filterSwitch.enabled,
            off = stringResource(Res.string.filter_all),
            on = stringResource(Res.string.achievements_unearned_only),
        ) {
                // The header at the top while its group's top shows there, or else the first row on show (not a header or the
                // tail): the list is put back at it, or the nearest one left.
                val visible = listState.layoutInfo.visibleItemsInfo
                val firstIndex = listState.firstVisibleItemIndex
                filterAnchor = visible.firstOrNull { info -> info.index == firstIndex && info.contentType == HEADER_CONTENT_TYPE }
                    ?.let { info -> info.key as String to listState.firstVisibleItemScrollOffset }
                    ?: visible
                        .filter { info -> (info.key as? String)?.let { key -> !key.startsWith("group-") && key != "empty" && key != "tail-space" } == true }
                        .minByOrNull { info -> info.offset }
                        ?.let { info -> info.key as String to -info.offset }
            viewModel.setLockedOnly(it)
        }
    }

    ScreenScaffold(
        title = stringResource(Res.string.achievements_title),
        onBack = onBack,
        modifier = modifier,
        wide = true,
        // In landscape the count follows the back arrow and the switch ends level with the list's end edge, either side of the title.
        startActions = {
            if (LocalLandscapePage.current && state.isLoaded) unlockedCount(Modifier.padding(start = 8.dp), true)
        },
        actions = {
            if (LocalLandscapePage.current && state.isLoaded && filterSwitch.shown) {
                Box(modifier = Modifier.padding(end = BACK_ARROW_OUTSET)) { lockedOnlySwitch() }
            }
        },
    ) {
        // Nothing but the title bar until the unlocks are read: drawn any sooner, the
        // page says "0 of 0 earned" and "Everything's earned" before the real list arrives. The page cover
        // is kept up over it meanwhile.
        if (!state.isLoaded) return@ScreenScaffold HoldPageCover()
        val pageColumns = if (LocalLandscapePage.current) LANDSCAPE_COLUMNS else 1
        SideEffect { columns = pageColumns }

        if (!LocalLandscapePage.current) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                unlockedCount(Modifier.weight(1f), false)
                if (filterSwitch.shown) lockedOnlySwitch()
            }
        }

        // The list fills the page's width; its scrollbar sits in the page's margin beside it, not over the cards.
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(LIST_SPACING),
            ) {
                if (groups.isEmpty()) {
                    item(key = "empty") {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(Res.string.achievements_all_unlocked),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                            )
                        }
                    }
                } else {
                    // Where each category's header sits in the list: one header item, then its rows.
                    val headerIndices = groups.runningFold(0) { index, group -> index + 1 + rowCount(group.items.size, pageColumns) }.dropLast(1)
                    groups.forEachIndexed { groupIndex, group ->
                        stickyHeader(key = headerKey(group.category), contentType = HEADER_CONTENT_TYPE) {
                            GroupHeader(
                                text = stringResource(group.category.label),
                                // The full category, not the "locked only" filtered rows.
                                counts = fullGroups.first { it.category == group.category }.items.let { all -> all.count { it.unlockedAt != null } to all.size },
                                onPrevious = headerIndices.getOrNull(groupIndex - 1)?.let { target ->
                                    { scope.launch { if (reduceMotion) listState.scrollToItem(target) else listState.smoothScrollToItem(target) } }
                                },
                                onNext = headerIndices.getOrNull(groupIndex + 1)?.let { target ->
                                    { scope.launch { if (reduceMotion) listState.scrollToItem(target) else listState.smoothScrollToItem(target) } }
                                },
                            )
                        }
                        // [pageColumns] to a row, each row keyed by its first achievement - one to a row in portrait, keyed as before.
                        items(group.items.chunked(pageColumns), key = { it.first().achievement.id }, contentType = { ROW_CONTENT_TYPE }) { row ->
                            val rowKey = row.first().achievement.id
                            Row(
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).hiddenUnderPinnedHeader(listState, rowKey),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                for (item in row) {
                                    // Its share of the row is this box's: a row with a tooltip has the tooltip's box around its card.
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        AchievementRow(
                                            item = item,
                                            superuserModeActive = superuserModeActive,
                                            onSuperuserLongPressTick = viewModel::onSuperuserLongPressTick,
                                            highlighted = item.achievement.id == highlightedAchievementId,
                                            modifier = Modifier.fillMaxHeight(),
                                        )
                                    }
                                }
                                // A row's last place left empty, so the card in it stays the width of the others.
                                repeat(pageColumns - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                            }
                        }
                    }
                    item(key = "tail-space", contentType = TAIL_CONTENT_TYPE) {
                        Spacer(Modifier.height(with(LocalDensity.current) { tailSpacePx.toDp() }))
                    }
                }
            }
            // Told which items are headers, which rows and which the tail, so its estimate of the rows not yet seen - and so the
            // thumb's size and speed - holds steady as the list scrolls past each kind.
            val headerItems = remember(groups, pageColumns) { groups.runningFold(0) { index, group -> index + 1 + rowCount(group.items.size, pageColumns) }.dropLast(1).toSet() }
            val tailItem = remember(groups, pageColumns) { groups.sumOf { 1 + rowCount(it.items.size, pageColumns) } }
            LazyListScrollbar(
                listState = listState,
                modifier = Modifier.offset(x = LIST_SCROLLBAR_OFFSET),
                contentTypeOf = { index ->
                    when (index) {
                        in headerItems -> HEADER_CONTENT_TYPE
                        tailItem -> TAIL_CONTENT_TYPE
                        else -> ROW_CONTENT_TYPE
                    }
                },
                // The tail's height is the screen's own sum, before it's ever scrolled to.
                sizeOf = { index -> tailSpacePx.takeIf { index == tailItem } },
            )
        }
    }
}

private val COUNT_SIDE_PADDING = 16.dp
private val ONLINE_ICON_SIZE = 20.dp
private val ONLINE_ICON_SIZE_COMPACT = 18.dp
private val ONLINE_ICON_GAP = 6.dp

/**
 * The count, with [mark] centred in the gap between the count's end and the card's. The count gets all the width that leaves
 * [ONLINE_ICON_GAP] before the mark and [COUNT_SIDE_PADDING] after it, and sits as it would centred together with the mark at that gap.
 */
@Composable
private fun CountWithMark(count: @Composable () -> Unit, mark: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout(content = { count(); mark() }, modifier = modifier) { measurables, constraints ->
        val side = COUNT_SIDE_PADDING.roundToPx()
        val gap = ONLINE_ICON_GAP.roundToPx()
        val markPlaceable = measurables[1].measure(Constraints())
        val countMax = if (constraints.hasBoundedWidth) (constraints.maxWidth - 2 * side - gap - markPlaceable.width).coerceAtLeast(0) else Constraints.Infinity
        val countPlaceable = measurables[0].measure(Constraints(maxWidth = countMax))
        val width = constraints.constrainWidth(2 * side + countPlaceable.width + gap + markPlaceable.width)
        val height = constraints.constrainHeight(maxOf(countPlaceable.height, markPlaceable.height))
        val countX = (width - countPlaceable.width - gap - markPlaceable.width) / 2
        val countEnd = countX + countPlaceable.width
        layout(width, height) {
            countPlaceable.placeRelative(countX, (height - countPlaceable.height) / 2)
            markPlaceable.placeRelative(countEnd + (width - countEnd - markPlaceable.width) / 2, (height - markPlaceable.height) / 2)
        }
    }
}

/**
 * A theme's subheader, in [categoryHeaderStyle] as the Styles page's category titles are.
 * Pinned to the top of the list while its category scrolls by, so it's a plain [Card] rather than
 * the bare [Text] this would otherwise be - the same rounded, opaque shape every other surface on
 * this screen uses - since rows now scroll directly underneath it and would show through bare text.
 *
 * The up/down arrows on its right jump to the previous/next category's header, which then pins in
 * this one's place - a long list is otherwise a lot of flinging to get from Milestones to
 * Easter Eggs. A null [onPrevious]/[onNext] (the first/last category) greys that arrow out rather
 * than removing it, so the pair always sits in the same place. They're stock icon buttons, so the
 * header is the 48dp minimum touch height rather than the bare label's.
 */
@Composable
private fun GroupHeader(text: String, counts: Pair<Int, Int>, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val complete = counts.first == counts.second
            val color = if (complete) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            val spokenCount = stringResource(Res.string.achievements_earned_count, counts.first, counts.second)
            // The count after the label, as one heading.
            val titleModifier = Modifier.weight(1f).padding(start = 12.dp).semantics {
                heading()
                contentDescription = "$text, $spokenCount"
            }
            if (LocalDensity.current.isLargeFont) {
                WholeWordsText(text = text, style = categoryHeaderStyle, color = color, modifier = titleModifier)
            } else {
                Text(text = text, style = categoryHeaderStyle, color = color, modifier = titleModifier)
            }
            // The heading above already speaks the count.
            Text(
                text = stringResource(Res.string.achievements_category_count, counts.first, counts.second),
                style = categoryHeaderStyle,
                color = color,
                modifier = Modifier.padding(horizontal = 8.dp).clearAndSetSemantics { },
            )
            UpDownButtons(
                onUp = { onPrevious?.invoke() },
                onDown = { onNext?.invoke() },
                upEnabled = onPrevious != null,
                downEnabled = onNext != null,
                upDescription = stringResource(Res.string.achievements_previous_category_cd),
                downDescription = stringResource(Res.string.achievements_next_category_cd),
            )
        }
    }
}

/**
 * [superuserModeActive] wires a hand-rolled hold-to-repeat gesture onto the whole row - the same
 * "launch a ticking coroutine on down, cancel it on up" shape, rather than `combinedClickable`'s `onLongClick`, which only ever fires once. Every 500ms
 * ([AchievementsViewModel.SUPERUSER_TICK_MILLIS]) the press is held, [onSuperuserLongPressTick] is
 * called with a 1-based tick count; what it does with that is entirely the ViewModel's call - see
 * its doc comment. The tick loop cancels itself the moment the finger drags past touch slop or the
 * pointer change is otherwise consumed - this screen scrolls constantly, and without that check,
 * a finger that landed on a row on its way to scrolling past it kept ticking that same row for the
 * whole scroll.
 *
 * [highlighted] briefly flashes the row gold - see [AchievementScrollRequests] - rather than a
 * static colour swap, since it's not marking new state the way the unlocked/locked colours do,
 * just pointing at a row that was already whatever it was.
 */
@Composable
private fun AchievementRow(
    item: AchievementItem,
    superuserModeActive: Boolean,
    onSuperuserLongPressTick: (Achievement, Int) -> Unit,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    val unlocked = item.unlockedAt != null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The flash is gold, which the usual text, icon and border colours (light, or gold itself) vanish into: on it,
    // they all become the unlocked row's own blue instead.
    val flashInk = MaterialTheme.colorScheme.secondaryContainer
    // Fades in step with the card's own colour, so the text never sits dark on the old blue (or pale on the gold).
    val flash by animateFloatAsState(
        targetValue = if (highlighted) 1f else 0f,
        animationSpec = tween(ROW_FLASH_TRANSITION_MILLIS),
        label = "achievementRowFlashInk", // i18n: not translated - an animation label, not shown
    )
    fun ink(normal: Color): Color = lerp(normal, flashInk, flash)
    // The style(s) it unlocks: a tap's tip, and read with the row by TalkBack. Not while superuser mode holds the row.
    val rewardMessage = rewardTooltipMessage(item.achievement, unlocked)
    // Grand Tour, while locked, lists the modes it still needs: a tap's tip says how many, and a long press shows them.
    val missingModes = item.missingModes.takeUnless { unlocked || superuserModeActive }.orEmpty()
    val missingMessage = if (missingModes.isEmpty()) {
        null
    } else {
        stringResource(Res.string.achievements_missing_modes_tooltip, missingModes.size.grouped())
    }
    // And the modes it's limited to, where it's kept out of some.
    val tipMessage = listOfNotNull(modeTooltipMessage(item.achievement, unlocked), rewardMessage, missingMessage)
        .joinToString("\n").ifEmpty { null }?.takeUnless { superuserModeActive }
    val tooltipState = rememberAppTooltipState(persistent = true)
    val scope = rememberCoroutineScope()
    val showTip = stringResource(
        when {
            missingMessage != null -> Res.string.achievements_missing_modes_action
            rewardMessage != null -> Res.string.achievements_reward_show_action
            else -> Res.string.achievements_mode_show_action
        },
    )
    var showMissingModes by remember { mutableStateOf(false) }
    if (showMissingModes && missingMessage != null) MissingModesDialog(item, onDismiss = { showMissingModes = false })

    AppTooltip(message = tipMessage.orEmpty(), state = tooltipState, enabled = false) {
        Card(
            modifier = modifier
                .fillMaxWidth()
                // One stop for TalkBack: the title, the description (or "???"), when it was earned or how far along, and the
                // style it unlocks.
                .semantics(mergeDescendants = true) {}
                .then(
                    if (missingMessage != null) {
                        // A tooltip isn't announced, so a screen reader's one action is the dialog, which says the same and more.
                        Modifier.accessibleCombinedClickable(
                            onClick = { scope.launch { tooltipState.show() } },
                            onClickLabel = showTip,
                            onLongClick = { showMissingModes = true },
                            onLongClickLabel = showTip,
                            screenReaderClick = { showMissingModes = true },
                        )
                    } else if (tipMessage != null) {
                        Modifier.clickable(onClickLabel = showTip) { scope.launch { tooltipState.show() } }
                    } else {
                        Modifier
                    },
                )
                .pointerInput(superuserModeActive, item.achievement) {
                    if (!superuserModeActive) return@pointerInput
                    val touchSlop = viewConfiguration.touchSlop
                    // One awaitEachGesture per press, so no event slips through between the down and
                    // the tracking below; launch/cancel aren't suspending, so they can run against the
                    // outer coroutineScope from inside it.
                    coroutineScope {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var tickCount = 0
                            val tickJob = launch {
                                while (isActive) {
                                    lifecycle.delayWhileResumed(AchievementsViewModel.SUPERUSER_TICK_MILLIS)
                                    tickCount++
                                    onSuperuserLongPressTick(item.achievement, tickCount)
                                }
                            }
                            // Cancels the ticking the moment this stops reading as "holding one spot"
                            // - either the finger has dragged far enough to be a scroll of the list
                            // underneath it, not a stationary long press, or an ancestor (the
                            // LazyColumn's own scroll gesture) has already consumed the change, which
                            // is exactly what happens once a real scroll takes over. Without this, a
                            // press that started a long press but turned into a scroll (scrolling to
                            // see the next row while a finger happened to land on this one first) kept
                            // ticking the whole ride down the list, firing lock/unlock ticks against
                            // whichever row it started on.
                            do {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed || (change.position - down.position).getDistance() > touchSlop) break
                            } while (event.changes.any { it.pressed })
                            tickJob.cancel()
                        }
                    }
                },
            colors = CardDefaults.cardColors(
                containerColor = animateColorAsState(
                    targetValue = if (highlighted) {
                        GoldAccent
                        // Earned ones are lifted off the page; the rest stay at the page's own level.
                    } else if (unlocked) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    animationSpec = tween(ROW_FLASH_TRANSITION_MILLIS),
                    label = "achievementRowFlash", // i18n: not translated - an animation label, not shown
                ).value,
            ),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tint = ink(
                    if (unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(modifier = Modifier.size(40.dp)) {
                    Box(
                        modifier = Modifier.fillMaxSize().border(width = 1.dp, color = tint),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (unlocked) item.achievement.icon else LOCKED_ACHIEVEMENT_ICON,
                            contentDescription = null,
                            tint = if (unlocked) item.achievement.iconTintOrUnspecified(tint) else tint,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    if (item.achievement.unlocksStyle) StyleRewardStar(tint = tint)
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    // One line at titleSmall when it fits, stepped down to the 12sp floor, then wrapped (the banner's one line is its own rule).
                    ShrinkThenWrapText(
                        text = stringResource(item.achievement.title),
                        style = MaterialTheme.typography.titleSmall,
                        color = ink(LocalContentColor.current),
                    )
                    Text(
                        text = tooltipMarkup(
                            if (item.achievement.visibility == AchievementVisibility.HIDDEN && !unlocked) {
                                stringResource(Res.string.achievements_hidden_description)
                            } else {
                                stringResource(item.achievement.description)
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = ink(MaterialTheme.colorScheme.onSurfaceVariant),
                    )

                    when {
                        item.unlockedAt != null -> Text(
                            text = stringResource(Res.string.achievements_unlocked_at, timestamp(item.unlockedAt)),
                            style = MaterialTheme.typography.labelSmall,
                            color = ink(MaterialTheme.colorScheme.onSurfaceVariant),
                            modifier = Modifier.padding(top = 2.dp),
                        )

                        item.achievement.hasProgressBar -> ProgressRow(item, ::ink)
                    }
                    // Heard, not seen: the tip shows it on a tap.
                    if (tipMessage != null) Box(modifier = Modifier.semantics { contentDescription = tipMessage })
                }
            }
        }
    }
}

/**
 * Grand Tour's pop-up: every game mode, one to a line, the ones with a game finished struck through and faded, under how
 * many are left. TalkBack hears a finished one as "Classic, finished".
 */
@Composable
private fun MissingModesDialog(item: AchievementItem, onDismiss: () -> Unit) {
    val achievement = item.achievement
    LudoPlusDialog(
        icon = achievement.icon,
        iconTint = achievement.iconTintOrUnspecified(MaterialTheme.colorScheme.primary),
        title = stringResource(achievement.title),
        message = stringResource(Res.string.achievements_missing_modes_message, item.missingModes.size.grouped()),
        confirmLabel = stringResource(Res.string.common_ok),
        onConfirm = onDismiss,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            GameMode.entries.forEach { mode ->
                val finished = mode in item.finishedModes
                val name = stringResource(mode.displayName)
                val spoken = if (finished) stringResource(Res.string.achievements_mode_finished, name) else name
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (finished) FINISHED_MODE_ALPHA else 1f),
                    textDecoration = if (finished) TextDecoration.LineThrough else null,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { contentDescription = spoken },
                )
            }
        }
    }
}

/** A finished mode's fade in Grand Tour's pop-up: Material's disabled-content alpha. */
private const val FINISHED_MODE_ALPHA = 0.38f

/** The progress bar on a locked, countable achievement - a win streak, or a running total. */
@Composable
private fun ProgressRow(item: AchievementItem, ink: (Color) -> Color) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        LinearProgressIndicator(
            progress = { item.progressFraction },
            modifier = Modifier.fillMaxWidth(),
            color = ink(ProgressIndicatorDefaults.linearColor),
            trackColor = ink(ProgressIndicatorDefaults.linearTrackColor),
        )
        Text(
            text = stringResource(Res.string.achievements_progress, item.progress.grouped(), item.achievement.target.grouped()),
            style = MaterialTheme.typography.labelSmall,
            color = ink(MaterialTheme.colorScheme.onSurfaceVariant),
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/**
 * Stops a row drawing above the middle of the pinned category header. The row slides under the header and shows past the
 * header's rounded bottom corners, as anything behind a rounded card does. It's gone before the top corners, where the top
 * of the list would cut it flat. The pinned header is the topmost header in the list's layout: while the next one pushes
 * it up, its middle moves too, and the clip follows it.
 *
 * Only affects drawing. The header is laid out on top, so it still takes any touch in that area.
 * Reads [LazyListState.layoutInfo] during the draw pass, so scrolling only redraws the rows and
 * doesn't recompose them.
 */
private fun Modifier.hiddenUnderPinnedHeader(listState: LazyListState, key: Any): Modifier = drawWithContent {
    val visible = listState.layoutInfo.visibleItemsInfo
    val pinnedHeader = visible.filter { it.contentType == HEADER_CONTENT_TYPE }.minByOrNull { it.offset }
    val self = visible.firstOrNull { it.key == key }
    val hiddenHeight = if (pinnedHeader == null || self == null) 0f else (pinnedHeader.offset + pinnedHeader.size / 2 - self.offset).toFloat()
    when {
        hiddenHeight <= 0f -> drawContent()
        hiddenHeight >= size.height -> Unit
        else -> clipRect(top = hiddenHeight) { this@drawWithContent.drawContent() }
    }
}

/**
 * "Can only be earned in the 'Classic' and 'Chaos' modes", for an [achievement] kept out of some: none once it's earned, for
 * a hidden one, or for one that's a mode's own, which its description names.
 */
@Composable
private fun modeTooltipMessage(achievement: Achievement, unlocked: Boolean): String? {
    val modes = achievement.limitedModes
    if (modes.isEmpty() || unlocked || achievement.visibility == AchievementVisibility.HIDDEN || achievement.mode != null) return null
    // Each name kept on one line.
    val names = spokenList(modes.map { stringResource(Res.string.achievements_mode_quoted, stringResource(it.displayName).replace(' ', '\u00A0')) })
    return pluralStringResource(Res.plurals.achievements_mode_tooltip_only, modes.size, names)
}

/**
 * The sentence naming the style(s) an achievement unlocks, or null for one that unlocks none: several in one list, one
 * style's items named once ("'Starry' die and background"), as the unlock banner names them.
 */
@Composable
private fun rewardTooltipMessage(achievement: Achievement, unlocked: Boolean): String? {
    val rewards = achievement.styleRewards
    if (rewards.isEmpty()) return null
    val names = if (rewards.size > 1 && rewards.all { it.styleName == rewards[0].styleName && it.hiddenColours == 0 }) {
        stringResource(Res.string.achievements_styles_unlocked_named, stringResource(rewards[0].styleName), spokenList(rewards.map { stringResource(it.categoryNoun) }))
    } else {
        spokenList(rewards.map { it.description() })
    }
    return stringResource(if (unlocked) Res.string.achievements_reward_unlocked else Res.string.achievements_reward_locked, names)
}
