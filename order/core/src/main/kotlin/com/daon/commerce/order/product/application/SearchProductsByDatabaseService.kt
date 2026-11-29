package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ProductPageResult
import com.daon.commerce.order.product.application.dto.SearchProductsQuery
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.domain.ProductSearchCondition
import org.springframework.stereotype.Service

@Service
class SearchProductsByDatabaseService(
    private val productRepository: ProductRepository,
    private val productReadLimitHandler: ProductReadLimitHandler,
    private val productResultHandler: ProductResultHandler,
    private val productReadPolicy: ProductReadPolicy,
) {
    operator fun invoke(query: SearchProductsQuery): ProductPageResult {
        val found = productReadLimitHandler.runSearch {
            productResultHandler.resultsOf(
                products = productRepository.searchOnSale(
                    ProductSearchCondition(
                        keyword = query.keyword,
                        strategy = query.strategy,
                        category = query.category,
                        minPrice = query.minPrice,
                        maxPrice = query.maxPrice,
                        before = query.before,
                        limit = query.size + 1,
                    ),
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
