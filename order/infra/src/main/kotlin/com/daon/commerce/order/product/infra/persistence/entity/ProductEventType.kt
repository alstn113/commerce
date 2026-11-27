package com.daon.commerce.order.product.infra.persistence.entity

import com.daon.commerce.order.product.domain.event.ProductEvent

enum class ProductEventType {
    PRODUCT_CREATED,
    PRODUCT_UPDATED,
    PRODUCT_DELETED,
    ;

    companion object {
        fun of(event: ProductEvent): ProductEventType {
            return when (event) {
                is ProductEvent.Created -> PRODUCT_CREATED
                is ProductEvent.Updated -> PRODUCT_UPDATED
                is ProductEvent.Deleted -> PRODUCT_DELETED
            }
        }
    }
}
