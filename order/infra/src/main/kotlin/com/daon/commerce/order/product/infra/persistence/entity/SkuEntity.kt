package com.daon.commerce.order.product.infra.persistence.entity

import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "skus")
class SkuEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var productId: Long,
    var firstOptionValue: String,
    var secondOptionValue: String,
    var priceAmount: Long,
    var stock: Int,
    @Enumerated(EnumType.STRING)
    var status: SkuStatus,
    @Enumerated(EnumType.STRING)
    var productStatus: ProductStatus,
    var updatedAt: Instant,
) {
    fun toDomain(): Sku {
        return Sku(
            id = checkNotNull(id) { "sku not persisted" },
            productId = productId,
            firstOptionValue = firstOptionValue,
            secondOptionValue = secondOptionValue,
            price = priceAmount,
            stock = stock,
            status = status,
            productStatus = productStatus,
        )
    }
}
