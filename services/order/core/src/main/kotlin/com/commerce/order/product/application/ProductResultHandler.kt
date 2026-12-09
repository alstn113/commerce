package com.commerce.order.product.application

import com.commerce.order.product.application.dto.ProductResult
import com.commerce.order.product.domain.Product
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class ProductResultHandler(private val skuRepository: SkuRepository) {
    fun resultsOf(products: List<Product>, queryTimeout: Duration): List<ProductResult> {
        if (products.isEmpty()) {
            return emptyList()
        }
        val stocks = skuRepository.availableQuantityOf(
            productIds = products.map { product -> product.id },
            queryTimeout = queryTimeout,
        )
        return products.map { product ->
            ProductResult.from(
                product = product,
                availableQuantity = stocks[product.id] ?: 0,
            )
        }
    }
}
