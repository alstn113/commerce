package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ProductPageResult
import com.daon.commerce.order.product.application.dto.ScanProductsQuery
import com.daon.commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service

@Service
class ScanProductsService(
    private val productRepository: ProductRepository,
    private val productReadLimitHandler: ProductReadLimitHandler,
    private val productResultHandler: ProductResultHandler,
    private val productReadPolicy: ProductReadPolicy,
) {
    operator fun invoke(query: ScanProductsQuery): ProductPageResult {
        val found = productReadLimitHandler.runScan {
            productResultHandler.resultsOf(
                products = productRepository.scan(
                    afterId = query.afterId,
                    limit = query.size + 1,
                ),
                queryTimeout = productReadPolicy.queryTimeout,
            )
        }
        return ProductPageResult.from(
            found = found,
            size = query.size,
        )
    }
}
