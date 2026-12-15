package net.zodac.ludoplus.data.records

/**
 * [GameRecordRepository.fingerprint]'s answer: counts and sums over the records that move with every row added or
 * deleted, and the time of the last reset. A row is never changed in place, so the same fingerprint twice means the
 * records haven't changed.
 */
data class RecordsFingerprint(
    val records: Int,
    val endTimes: Double,
    val lastId: Long,
    val resetAt: Long,
)
