package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ProductDetailResult
import com.daon.commerce.order.product.application.dto.ProductQuery
import com.daon.commerce.order.product.application.dto.ProductSkuResult
import com.daon.commerce.order.product.application.exception.ProductNotFoundException
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.SkuStatus
import org.springframework.stereotype.Service

@Service
class GetProductService(
    private val productRepository: ProductRepository,
    private val skuRepository: SkuRepository,
    private val productResultHandler: ProductResultHandler,
) {
    operator fun invoke(query: ProductQuery): ProductDetailResult {
        val product = productRepository.find(query.productId)
        if (product == null || !product.isOnSale) {
            throw ProductNotFoundException()
        }
        return ProductDetailResult(
            product = productResultHandler.resultsOf(listOf(product)).single(),
            optionNames = product.optionNames,
            skus = skuRepository
                .findByProduct(product.id)
                .filter { sku -> sku.status == SkuStatus.ON_SALE }
                .map { sku -> ProductSkuResult.from(sku) },
        )
    }
}
