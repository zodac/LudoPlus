package net.zodac.ludoplus.data.settings

import net.zodac.ludoplus.model.StoredId

/**
 * The player's "Captures" setting: how a captured pawn goes back to its yard while pawns move ([MotionGroup.PAWN_MOVE]).
 * [BOUNCE] throws it there in an arc; [REWIND] runs it back along the track, sped up, tile by tile to its start tile and
 * into its yard, so the ground it lost is seen. Saved by [id]; [BOUNCE] is the default.
 */
enum class CaptureAnimation(override val id: String) : StoredId {
    BOUNCE("BOUNCE"),
    REWIND("REWIND"),
    ;

    companion object {
        val default = BOUNCE
    }
}
