package com.daon.commerce.order.cancel.application.port

import com.daon.commerce.order.cancel.application.dto.PgCancelRequest
import java.time.Instant

interface PgCancelRequestRepository {
    fun record(request: PgCancelRequest): PgCancelRequest

    fun markDone(key: String, now: Instant)

    fun discardUnsent(keys: Collection<String>)
}
