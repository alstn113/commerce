package com.daon.commerce.order.cancel.infra.persistence.entity

import com.daon.commerce.order.cancel.application.dto.PgCancelRequest
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "pg_cancel_requests")
class PgCancelRequestEntity(
    @Id
    var idempotencyKey: String,
    var attemptId: String,
    var paymentKey: String,
    var amount: Long,
    var reason: String,
    var firstSentAt: Instant,
    var completedAt: Instant?,
) {
    fun toRequest(): PgCancelRequest {
        return PgCancelRequest(
            key = idempotencyKey,
            attemptId = attemptId,
            paymentKey = paymentKey,
            amount = amount,
            reason = reason,
            firstSentAt = firstSentAt,
        )
    }
}
