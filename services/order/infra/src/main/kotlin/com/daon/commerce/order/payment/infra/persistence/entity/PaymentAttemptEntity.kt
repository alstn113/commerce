package com.daon.commerce.order.payment.infra.persistence.entity

import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.payment.domain.PaymentAttempt
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "payment_attempts")
class PaymentAttemptEntity(
    @Id
    var id: String,
    var orderId: Long,
    @Enumerated(EnumType.STRING)
    var status: AttemptStatus,
    var paymentKey: String? = null,
    var userCouponId: Long?,
    var usageId: String?,
    var discountAmount: Long = 0,
    var amount: Long? = null,
    var createdAt: Instant,
    var updatedAt: Instant,
    var approvedAt: Instant? = null,
) {
    fun toDomain(): PaymentAttempt {
        return PaymentAttempt(
            id = id,
            orderId = orderId,
            status = status,
            userCouponId = userCouponId,
            usageId = usageId,
            discount = discountAmount,
            amount = amount,
        )
    }
}
