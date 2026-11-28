package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ProductQuery
import com.daon.commerce.order.product.application.dto.ProductResult
import com.daon.commerce.order.product.application.exception.ProductNotFoundException
import com.daon.commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service

@Service
class GetProductService(
    private val productRepository: ProductRepository,
    private val productResultHandler: ProductResultHandler,
) {
    operator fun invoke(query: ProductQuery): ProductResult {
        val product = productRepository.find(query.productId)
        if (product == null || !product.isOnSale) {
            throw ProductNotFoundException()
        }
        return productResultHandler.resultsOf(listOf(product)).single()
    }
}
