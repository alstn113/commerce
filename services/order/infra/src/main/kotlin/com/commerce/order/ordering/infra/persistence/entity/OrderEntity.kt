package com.commerce.order.ordering.infra.persistence.entity

import com.commerce.order.common.domain.CancelFault
import com.commerce.order.ordering.domain.Order
import com.commerce.order.ordering.domain.OrderStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Duration
import java.time.Instant

@Entity
@Table(name = "orders")
class OrderEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var userId: Long,
    var checkoutId: Long,
    @Enumerated(EnumType.STRING)
    var status: OrderStatus,
    var totalAmount: Long,
    var discountAmount: Long = 0,
    var amountAfterDiscount: Long,
    var activeAttemptId: String? = null,
    var paymentStartDeadline: Instant,
    var createdAt: Instant,
    var reservationDeadline: Instant? = null,
    var cancelCompletedAt: Instant? = null,
    @Enumerated(EnumType.STRING)
    var cancelFault: CancelFault? = null,
    var couponResult: String? = null,
    var lineItemCount: Int,
    var representativeName: String,
    var canceledUnitCount: Int = 0,
    var canceledAmount: Long = 0,
) {
    fun toDomain(): Order {
        return Order(
            id = checkNotNull(id) { "order not persisted" },
            userId = userId,
            status = status,
            total = totalAmount,
            amountAfterDiscount = amountAfterDiscount,
            paymentStartDeadline = paymentStartDeadline,
            reservationDeadline = reservationDeadline ?: createdAt.plus(LEGACY_RESERVATION_LIMIT),
            activeAttemptId = activeAttemptId,
        )
    }

    companion object {
        val LEGACY_RESERVATION_LIMIT: Duration = Duration.ofMinutes(30)
    }
}
