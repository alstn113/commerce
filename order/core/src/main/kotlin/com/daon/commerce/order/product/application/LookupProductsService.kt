package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.LookupProductsQuery
import com.daon.commerce.order.product.application.dto.ProductResult
import com.daon.commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service

@Service
class LookupProductsService(
    private val productRepository: ProductRepository,
    private val productReadLimitHandler: ProductReadLimitHandler,
    private val productResultHandler: ProductResultHandler,
    private val productReadPolicy: ProductReadPolicy,
) {
    operator fun invoke(query: LookupProductsQuery): List<ProductResult> {
        return productReadLimitHandler.runLookup {
            productResultHandler.resultsOf(
                products = productRepository.findAll(query.productIds.distinct()),
                queryTimeout = productReadPolicy.lookupQueryTimeout,
            )
        }
    }
}
