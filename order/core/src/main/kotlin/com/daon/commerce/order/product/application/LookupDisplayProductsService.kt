package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.DisplayProductResult
import com.daon.commerce.order.product.application.dto.LookupDisplayProductsQuery
import com.daon.commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service

@Service
class LookupDisplayProductsService(
    private val productRepository: ProductRepository,
    private val productReadLimitHandler: ProductReadLimitHandler,
    private val productResultHandler: ProductResultHandler,
    private val productReadPolicy: ProductReadPolicy,
) {
    operator fun invoke(query: LookupDisplayProductsQuery): List<DisplayProductResult> {
        return productReadLimitHandler.runDisplayLookup {
            productResultHandler
                .resultsOf(
                    products = productRepository.findAll(query.productIds.distinct()),
                    queryTimeout = productReadPolicy.lookupQueryTimeout,
                )
                .map { result -> DisplayProductResult.from(result) }
        }
    }
}
