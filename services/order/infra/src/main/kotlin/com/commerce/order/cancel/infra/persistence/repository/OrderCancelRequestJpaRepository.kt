package com.commerce.order.cancel.infra.persistence.repository

import com.commerce.order.cancel.infra.persistence.entity.OrderCancelRequestEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface OrderCancelRequestJpaRepository : JpaRepository<OrderCancelRequestEntity, Long> {
    fun findByOrderIdAndUserIdAndIdempotencyKey(
        orderId: Long,
        userId: Long,
        idempotencyKey: String,
    ): OrderCancelRequestEntity?

    @Modifying
    @Query(
        """
        update OrderCancelRequestEntity request
        set request.refundAmount = :refundAmount
        where request.orderId = :orderId and request.idempotencyKey = :idempotencyKey
            and request.refundAmount is null
        """,
    )
    fun complete(orderId: Long, idempotencyKey: String, refundAmount: Long): Int
}
