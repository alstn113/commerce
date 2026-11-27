package com.daon.commerce.order.product.application.port

import com.daon.commerce.order.product.application.dto.ClaimedProductEvent
import com.daon.commerce.order.product.domain.event.ProductEvent
import java.time.Instant

interface ProductEventRepository {
    fun record(
        event: ProductEvent,
        occurredAt: Instant,
    )

    fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<ClaimedProductEvent>

    fun markPublished(
        ids: Collection<Long>,
        token: String,
    )

    fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
    )

    fun purgePublished(before: Instant): Int
}
