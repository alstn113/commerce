package com.commerce.order.product.domain

fun product(
    id: Long = 42,
    name: String = "애플워치 SE",
    category: String = "cat-017",
    price: Long = 299_000,
    optionNames: List<String> = listOf("색상", "사이즈"),
    status: ProductStatus = ProductStatus.ON_SALE,
    version: Long = 7,
): Product {
    return Product(
        id = id,
        name = name,
        category = category,
        price = price,
        optionNames = optionNames,
        status = status,
        version = version,
    )
}
