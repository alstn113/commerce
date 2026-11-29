package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ProductResult
import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.Product
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class ProductResultHandler(private val skuRepository: SkuRepository) {
    fun resultsOf(products: List<Product>, queryTimeout: Duration): List<ProductResult> {
        if (products.isEmpty()) {
            return emptyList()
        }
        val stocks = skuRepository.availableStockOf(
            productIds = products.map { product -> product.id },
            queryTimeout = queryTimeout,
        )
        return products.map { product ->
            ProductResult.from(
                product = product,
                stock = stocks[product.id] ?: 0,
            )
        }
    }
}
