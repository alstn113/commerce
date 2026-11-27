package com.daon.commerce.order.product.application.port

interface ProductRepository {
    fun create(
        name: String,
        price: Long,
        stock: Int,
    ): Long

    fun changePrice(
        productId: Long,
        price: Long,
    )

    fun decreaseStock(
        productId: Long,
        quantity: Int,
    ): Boolean

    fun increaseStock(
        productId: Long,
        quantity: Int,
    )

    fun lockAll(productIds: Collection<Long>)

    fun stockOf(productIds: Collection<Long>): Map<Long, Int>
}
