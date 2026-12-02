package net.zodac.ludoplus.game.style

/**
 * The four kinds of table art a player picks on the Styles screen, in its order: each one's [registry] and its pick in
 * a [SavedStyles]. For code that does the same to every category - resetting locked picks, checking for a non-default
 * table - rather than one line per category. Its art is `ui.style`'s `catalog`, and where its pick is saved
 * `data.settings`' `SettingsRepository.setStyleId`.
 */
enum class StyleCategory(
    val registry: StyleRegistry,
    /** The pick in a [SavedStyles]. */
    val pickIn: (SavedStyles) -> String,
) {
    BOARD(BoardStyleRegistry, SavedStyles::boardStyleId),
    PAWNS(PawnStyleRegistry, SavedStyles::pawnStyleId),
    DICE(DiceStyleRegistry, SavedStyles::diceStyleId),
    BACKGROUND(TableBackgroundRegistry, SavedStyles::tableBackgroundId),
}
