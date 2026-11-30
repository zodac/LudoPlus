package net.zodac.ludoplus.netplay

import kotlin.random.Random

/**
 * A room's join code: [LENGTH] characters from [ALPHABET], which leaves out the look-alikes (0 and O; 1, I, and L; U
 * and V kept apart by leaving out U): 30^6, about 729 million codes. The host's [Netplay] claims one for its room,
 * drawing another on a clash; a guest types it, read through [normalise]. See `.claude/NETPLAY.md`, "The relay's shape".
 */
object JoinCode {
    const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val LENGTH = 6

    /** A new code, at random. */
    fun generate(random: Random = Random.Default): String = buildString { repeat(LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    /**
     * [typed] as a code: upper-cased, with what the alphabet leaves out dropped (spaces, dashes, a look-alike), and cut to
     * [LENGTH].
     */
    fun normalise(typed: String): String = typed.uppercase().filter { it in ALPHABET }.take(LENGTH)

    /** Whether [code] is a whole code: [LENGTH] characters, each in [ALPHABET]. */
    fun isValid(code: String): Boolean = code.length == LENGTH && code.all { it in ALPHABET }
}
