package net.zodac.ludoplus.ui.common

import androidx.compose.foundation.text.input.InputTransformation

/** An [InputTransformation] that puts [rewrite] of the whole text in its place after each edit, where that differs. */
fun rewriteInput(rewrite: (String) -> String): InputTransformation = InputTransformation {
    val typed = asCharSequence().toString()
    val kept = rewrite(typed)
    if (kept != typed) replace(0, length, kept)
}
