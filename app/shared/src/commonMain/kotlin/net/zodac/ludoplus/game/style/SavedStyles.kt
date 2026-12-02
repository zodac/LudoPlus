package net.zodac.ludoplus.game.style

import net.zodac.ludoplus.model.AchievementsState

/**
 * The four saved Styles picks, as ids, with the achievements and the purchase that decide which of them are unlocked -
 * everything the game screen and the Styles screen need to draw a player's picks. Ids rather than the styles
 * themselves, as in [net.zodac.ludoplus.data.settings.SettingsRepository]: resolving them is the UI's job.
 */
data class SavedStyles(
    val boardStyleId: String,
    val pawnStyleId: String,
    val diceStyleId: String,
    val tableBackgroundId: String,
    val achievements: AchievementsState,
    /** Whether the "Unlock all styles" purchase unlocks every style. */
    val ownsAllStyles: Boolean = false,
)
