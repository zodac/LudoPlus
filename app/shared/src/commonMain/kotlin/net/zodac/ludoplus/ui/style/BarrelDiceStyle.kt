package net.zodac.ludoplus.ui.style

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.zodac.ludoplus.ui.theme.BarrelDiceBottom
import net.zodac.ludoplus.ui.theme.BarrelDicePipColor
import net.zodac.ludoplus.ui.theme.BarrelDiceTop

/** The Classic die in Oak [DiceStyle]: a honey-oak die with off-white pips. */
object BarrelDiceStyle : DiceStyle {
    override val id: String = "classic_oak"

    @Composable
    override fun Die(value: Int, modifier: Modifier) =
        BeveledDie(value, BarrelDiceTop, BarrelDiceBottom, BarrelDicePipColor, modifier)
}
