package com.daon.commerce.order.ordering.infra.persistence.entity

import com.daon.commerce.order.ordering.application.dto.OrderItemResult
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "order_items")
class OrderItemEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var orderId: Long,
    var skuId: Long,
    var productId: Long,
    var productName: String,
    var optionSummary: String,
    var unitPrice: Long,
    var quantity: Int,
) {
    fun toResult(): OrderItemResult {
        return OrderItemResult(
            itemId = checkNotNull(id) { "order item not persisted" },
            skuId = skuId,
            productId = productId,
            productName = productName,
            optionSummary = optionSummary,
            unitPrice = unitPrice,
            quantity = quantity,
        )
    }
}
