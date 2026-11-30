package com.commerce.order.checkout.infra.persistence.entity

import com.commerce.order.checkout.domain.Checkout
import com.commerce.order.checkout.domain.CheckoutItem
import com.commerce.order.checkout.domain.CheckoutStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "checkouts")
class CheckoutEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var userId: Long,
    @Enumerated(EnumType.STRING)
    var status: CheckoutStatus,
    var totalAmount: Long,
    var discountAmount: Long = 0,
    var userCouponId: Long? = null,
    var orderId: Long? = null,
    var expiresAt: Instant,
    var createdAt: Instant,
) {
    fun toDomain(items: List<CheckoutItem>): Checkout {
        return Checkout(
            id = checkNotNull(id) { "checkout not persisted" },
            userId = userId,
            status = status,
            items = items,
            userCouponId = userCouponId,
            discountAmount = discountAmount,
            expiresAt = expiresAt,
            orderId = orderId,
        )
    }
}
