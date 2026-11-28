package com.daon.commerce.order.product.infra.persistence.entity

import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "products")
class ProductEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var name: String,
    var representativeAmount: Long,
    var firstOptionName: String?,
    var secondOptionName: String?,
    var category: String,
    @Enumerated(EnumType.STRING)
    var status: ProductStatus,
    var version: Long,
    var updatedAt: Instant,
) {
    fun toDomain(): Product {
        return Product(
            id = checkNotNull(id) { "product not persisted" },
            name = name,
            category = category,
            price = representativeAmount,
            optionNames = listOfNotNull(firstOptionName, secondOptionName),
            status = status,
            version = version,
        )
    }
}
