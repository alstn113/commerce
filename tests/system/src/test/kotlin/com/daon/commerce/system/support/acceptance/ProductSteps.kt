package com.daon.commerce.system.support.acceptance

import com.daon.commerce.order.product.application.dto.CreateProductCommand
import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.system.support.AbstractAcceptanceTest

class ProductSteps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun create(price: Long, stock: Int = 100): Long {
        return acceptanceTest.createProductService(
            CreateProductCommand(
                name = "상품$price",
                skus = listOf(NewSku(price = price, stock = stock)),
            ),
        ).productId
    }

    fun stock(productId: Long): Int {
        return acceptanceTest.stock(productId)
    }
}
