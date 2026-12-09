package com.commerce.order.product.domain

fun sku(
    id: Long,
    price: Long = 1_000,
    availableQuantity: Int = 5,
    status: SkuStatus = SkuStatus.ON_SALE,
    productStatus: ProductStatus = ProductStatus.ON_SALE,
    firstOptionValue: String = "",
    secondOptionValue: String = "",
    productId: Long = 42,
): Sku {
    return Sku(
        id = id,
        productId = productId,
        firstOptionValue = firstOptionValue,
        secondOptionValue = secondOptionValue,
        price = price,
        availableQuantity = availableQuantity.toLong(),
        status = status,
        productStatus = productStatus,
    )
}
