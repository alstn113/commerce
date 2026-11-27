package com.daon.commerce.order.ordering.infra.persistence.entity

import com.daon.commerce.order.ordering.application.dto.OrderUnitResult
import com.daon.commerce.order.ordering.domain.OrderUnit
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "order_units")
class OrderUnitEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var orderId: Long,
    var itemId: Long,
    var productId: Long,
    var unitPrice: Long,
    var discount: Long = 0,
    var paid: Long,
    var canceledAt: Instant? = null,
) {
    fun toDomain(): OrderUnit {
        return OrderUnit(
            id = checkNotNull(id) { "order unit not persisted" },
            itemId = itemId,
            productId = productId,
            price = unitPrice,
            paid = paid,
        )
    }

    fun toResult(): OrderUnitResult {
        return OrderUnitResult(
            unitId = checkNotNull(id),
            itemId = itemId,
            unitPrice = unitPrice,
            discount = discount,
            paid = paid,
            canceled = canceledAt != null,
        )
    }
}
