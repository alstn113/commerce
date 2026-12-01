package com.commerce.order.cancel.infra.persistence.entity

import com.commerce.order.cancel.application.dto.OrderCancelRequest
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "order_cancel_requests")
class OrderCancelRequestEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var orderId: Long,
    var userId: Long,
    var idempotencyKey: String,
    var fingerprint: String,
    var unitIds: String,
    var refundAmount: Long? = null,
    var createdAt: Instant,
) {
    fun toRequest(): OrderCancelRequest {
        return OrderCancelRequest(
            orderId = orderId,
            userId = userId,
            idempotencyKey = idempotencyKey,
            fingerprint = fingerprint,
            unitIds = unitIds.split(UNIT_ID_SEPARATOR).map { unitId -> unitId.toLong() },
            refundAmount = refundAmount,
        )
    }

    companion object {
        const val UNIT_ID_SEPARATOR = ","

        fun from(request: OrderCancelRequest, now: Instant): OrderCancelRequestEntity {
            return OrderCancelRequestEntity(
                orderId = request.orderId,
                userId = request.userId,
                idempotencyKey = request.idempotencyKey,
                fingerprint = request.fingerprint,
                unitIds = request.unitIds.joinToString(UNIT_ID_SEPARATOR),
                refundAmount = request.refundAmount,
                createdAt = now,
            )
        }
    }
}
