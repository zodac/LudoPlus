package net.zodac.ludoplus.netplay

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The join code: its alphabet, a new one drawn, and one typed read as a code. */
class JoinCodeTest {

    @Test
    fun `the alphabet has no look-alikes - and no letter twice`() {
        for (lookAlike in "01OILU") assertFalse(lookAlike in JoinCode.ALPHABET, "$lookAlike")
        assertEquals(JoinCode.ALPHABET.length, JoinCode.ALPHABET.toSet().size)
        assertEquals(30, JoinCode.ALPHABET.length)
    }

    @Test
    fun `a new code is whole - and draws on the whole alphabet`() {
        val random = Random(1)
        val codes = List(500) { JoinCode.generate(random) }
        codes.forEach { assertTrue(JoinCode.isValid(it), it) }
        assertEquals(JoinCode.ALPHABET.toSet(), codes.joinToString("").toSet())
    }

    @Test
    fun `a typed code is upper-cased - its spaces - dashes - and look-alikes dropped - and cut to length`() {
        assertEquals("ABC234", JoinCode.normalise("abc 234"))
        assertEquals("ABC234", JoinCode.normalise("ABC-234-XYZ"))
        assertEquals("AB", JoinCode.normalise("a0b1"))
        assertFalse(JoinCode.isValid("AB"))
        assertFalse(JoinCode.isValid("ABC23O"))
        assertTrue(JoinCode.isValid("ABC234"))
    }
}
