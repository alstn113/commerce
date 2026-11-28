package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ProductDetailResult
import com.daon.commerce.order.product.application.dto.ProductQuery
import com.daon.commerce.order.product.application.dto.ProductResult
import com.daon.commerce.order.product.application.dto.ProductSkuResult
import com.daon.commerce.order.product.application.exception.ProductNotFoundException
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.ProductSnapshot
import com.daon.commerce.order.product.domain.SkuStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional

@Service
class GetProductService(private val productRepository: ProductRepository, private val skuRepository: SkuRepository) {
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    operator fun invoke(query: ProductQuery): ProductDetailResult {
        val product = productRepository.find(query.productId)
        if (product == null || !product.isOnSale) {
            throw ProductNotFoundException()
        }
        val snapshot = ProductSnapshot(
            product = product,
            skus = skuRepository.findByProduct(product.id),
        )
        return ProductDetailResult(
            product = ProductResult.from(snapshot),
            optionNames = product.optionNames,
            skus = snapshot.skus
                .filter { sku -> sku.status == SkuStatus.ON_SALE }
                .map { sku -> ProductSkuResult.from(sku) },
        )
    }
}
