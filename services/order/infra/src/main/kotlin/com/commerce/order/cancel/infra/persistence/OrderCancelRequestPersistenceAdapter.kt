package com.commerce.order.cancel.infra.persistence

import com.commerce.order.cancel.application.OrderCancelRequestRepository
import com.commerce.order.cancel.application.dto.OrderCancelRequest
import com.commerce.order.cancel.infra.persistence.entity.OrderCancelRequestEntity
import com.commerce.order.cancel.infra.persistence.repository.OrderCancelRequestJpaRepository
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class OrderCancelRequestPersistenceAdapter(
    private val orderCancelRequestJpaRepository: OrderCancelRequestJpaRepository,
) : OrderCancelRequestRepository {
    override fun find(orderId: Long, userId: Long, idempotencyKey: String): OrderCancelRequest? {
        return orderCancelRequestJpaRepository
            .findByOrderIdAndUserIdAndIdempotencyKey(
                orderId = orderId,
                userId = userId,
                idempotencyKey = idempotencyKey,
            )?.toRequest()
    }

    override fun record(request: OrderCancelRequest, now: Instant) {
        orderCancelRequestJpaRepository.saveAndFlush(
            OrderCancelRequestEntity.from(
                request = request,
                now = now,
            ),
        )
    }

    override fun complete(orderId: Long, idempotencyKey: String, refundAmount: Long) {
        val completed = orderCancelRequestJpaRepository.complete(
            orderId = orderId,
            idempotencyKey = idempotencyKey,
            refundAmount = refundAmount,
        )
        check(completed == 1) { "order $orderId: cancel request $idempotencyKey not completed" }
    }
}
