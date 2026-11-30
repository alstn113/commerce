package com.daon.commerce.order.product.domain.event

import com.daon.commerce.order.product.domain.ProductSnapshot

sealed class ProductEvent {
    abstract val snapshot: ProductSnapshot

    data class Created(override val snapshot: ProductSnapshot) : ProductEvent()

    data class Updated(override val snapshot: ProductSnapshot) : ProductEvent()

    data class Deleted(override val snapshot: ProductSnapshot) : ProductEvent()
}
