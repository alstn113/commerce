package com.commerce.system.support

import java.sql.Timestamp
import java.time.Instant

fun Instant.toTimestamp(): Timestamp {
    return Timestamp.from(this)
}
