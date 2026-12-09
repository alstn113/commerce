package com.commerce.order.ordering.infra.persistence.entity

import com.commerce.order.ordering.application.dto.OrderItemUnitResult
import com.commerce.order.ordering.domain.OrderItemUnit
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "order_item_units")
class OrderItemUnitEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var orderId: Long,
    var orderItemId: Long,
    var skuId: Long,
    var productId: Long,
    var unitPrice: Long,
    var discountAmount: Long = 0,
    var amountAfterDiscount: Long,
    var canceledAt: Instant? = null,
) {
    fun toDomain(): OrderItemUnit {
        return OrderItemUnit(
            id = checkNotNull(id) { "order item unit not persisted" },
            orderItemId = orderItemId,
            productId = productId,
            skuId = skuId,
            price = unitPrice,
            amountAfterDiscount = amountAfterDiscount,
        )
    }

    fun toResult(): OrderItemUnitResult {
        return OrderItemUnitResult(
            unitId = checkNotNull(id),
            orderItemId = orderItemId,
            unitPrice = unitPrice,
            discount = discountAmount,
            amountAfterDiscount = amountAfterDiscount,
            canceled = canceledAt != null,
        )
    }
}
