package net.zodac.ludoplus.data.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import net.zodac.ludoplus.data.achievements.AchievementStore
import net.zodac.ludoplus.game.style.SavedStyles
import net.zodac.ludoplus.model.AchievementsState

/**
 * [SavedStyles] as it changes. The app holds one of these open for its whole life
 * ([net.zodac.ludoplus.app.AppContainer.savedStyles]), so a screen opened later has the picks the
 * moment it's composed rather than a frame or two after.
 */
fun savedStylesFlow(settings: SettingsRepository, achievements: AchievementStore?, ownsAllStyles: Flow<Boolean>): Flow<SavedStyles> =
    combine(
        settings.boardStyleId,
        settings.pawnStyleId,
        settings.diceStyleId,
        settings.tableBackgroundId,
        achievements?.state ?: flowOf(AchievementsState()),
    ) { boardId, pawnId, diceId, backgroundId, achievementsState ->
        SavedStyles(boardId, pawnId, diceId, backgroundId, achievementsState)
    }.combine(ownsAllStyles) { styles, owns -> styles.copy(ownsAllStyles = owns) }
