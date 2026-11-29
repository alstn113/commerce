package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ListProductsQuery
import com.daon.commerce.order.product.application.dto.ProductPageResult
import com.daon.commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service

@Service
class ListProductsService(
    private val productRepository: ProductRepository,
    private val productReadLimitHandler: ProductReadLimitHandler,
    private val productResultHandler: ProductResultHandler,
    private val productReadPolicy: ProductReadPolicy,
) {
    operator fun invoke(query: ListProductsQuery): ProductPageResult {
        val found = productReadLimitHandler.runLookup {
            productResultHandler.resultsOf(
                products = productRepository.findOnSale(
                    category = query.category,
                    before = query.before,
                    limit = query.size + 1,
                ),
                queryTimeout = productReadPolicy.lookupQueryTimeout,
            )
        }
        return ProductPageResult.from(
            found = found,
            size = query.size,
        )
    }
}
