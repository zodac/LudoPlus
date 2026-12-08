package net.zodac.ludoplus.data.settings

import net.zodac.ludoplus.model.StoredId

/**
 * The player's "Die side" setting: which side of the game screen's turn panel the die (or Two Dice's pair) is on, the
 * line saying what to do beside it. [LEFT] and [RIGHT] are the screen's own sides, in a right-to-left language too.
 * Saved by [id]; [LEFT] is the default.
 */
enum class DieSide(override val id: String) : StoredId {
    LEFT("LEFT"),
    RIGHT("RIGHT"),
    ;

    companion object {
        val default = LEFT
    }
}
