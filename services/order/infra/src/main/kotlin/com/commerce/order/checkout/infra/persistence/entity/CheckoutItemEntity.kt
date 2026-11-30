package com.commerce.order.checkout.infra.persistence.entity

import com.commerce.order.checkout.domain.CheckoutItem
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "checkout_items")
class CheckoutItemEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var checkoutId: Long,
    var skuId: Long,
    var productName: String,
    var optionSummary: String,
    var unitPrice: Long,
    var quantity: Int,
) {
    fun toDomain(): CheckoutItem {
        return CheckoutItem(
            skuId = skuId,
            productName = productName,
            optionSummary = optionSummary,
            unitPrice = unitPrice,
            quantity = quantity,
        )
    }
}
