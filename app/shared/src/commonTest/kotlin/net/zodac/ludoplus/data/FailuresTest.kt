package net.zodac.ludoplus.data

import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import net.zodac.ludoplus.diagnostics.Breadcrumbs

class FailuresTest {

    @Test
    fun `a failure is null - its result otherwise - but a cancellation is passed on`() {
        assertEquals(3, orNullOnFailure { 3 })
        assertNull(orNullOnFailure<Int> { error("disk full") })
        assertFailsWith<CancellationException> { orNullOnFailure { throw CancellationException("left the screen") } }
    }

    @Test
    fun `a failure leaves a breadcrumb naming the error's class - never its message - and a success none`() {
        Breadcrumbs.record("Before")
        orNullOnFailure { "fine" }
        assertEquals("Before", Breadcrumbs.recent.last())
        orNullOnFailure<Int> { throw IllegalStateException("Ada's save") }
        assertEquals("Failed: IllegalStateException", Breadcrumbs.recent.last())
    }
}
