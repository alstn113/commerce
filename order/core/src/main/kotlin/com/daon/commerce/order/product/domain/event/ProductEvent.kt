package com.daon.commerce.order.product.domain.event

import com.daon.commerce.order.product.domain.Product

sealed class ProductEvent {
    abstract val product: Product

    data class Created(override val product: Product) : ProductEvent()

    data class Updated(override val product: Product) : ProductEvent()

    data class Deleted(override val product: Product) : ProductEvent()
}
