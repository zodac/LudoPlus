package net.zodac.ludoplus.data

import kotlin.coroutines.cancellation.CancellationException
import net.zodac.ludoplus.diagnostics.Breadcrumbs

/**
 * [block]'s result, or null if it threw - except a [CancellationException], which is thrown on so a cancelled
 * coroutine still stops. `runCatching` catches that too, so it is not used around suspending calls.
 *
 * A failure leaves a breadcrumb ([Breadcrumbs]) naming the error's class, never its message, which could hold what a
 * player typed: a crash that follows says what went wrong before it.
 */
inline fun <T> orNullOnFailure(block: () -> T): T? =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Breadcrumbs.record("Failed: ${e::class.simpleName}")
        null
    }
