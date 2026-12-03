package net.zodac.ludoplus.netplay

/**
 * A failure of online play that isn't the relay out of reach or under load ([RelayNetplay]): the relay refused a request,
 * or App Check this install. Thrown for the crash page, whose report's title is its first line: what failed.
 */
class RelayException(message: String, cause: Throwable?) : RuntimeException(message, cause)
