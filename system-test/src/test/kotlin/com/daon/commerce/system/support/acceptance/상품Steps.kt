package com.daon.commerce.system.support.acceptance

import com.daon.commerce.order.product.application.dto.CreateProductCommand
import com.daon.commerce.system.support.AbstractAcceptanceTest

class 상품Steps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun 만든다(
        가격: Long,
        재고: Int = 100,
    ): Long {
        return acceptanceTest.createProductService(
            CreateProductCommand(
                name = "상품$가격",
                price = 가격,
                stock = 재고,
            ),
        )
    }

    fun 재고(상품ID: Long): Int {
        return acceptanceTest.stock(상품ID)
    }
}
