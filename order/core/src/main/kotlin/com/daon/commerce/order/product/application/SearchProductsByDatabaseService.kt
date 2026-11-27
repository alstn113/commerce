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
) {
    operator fun invoke(query: SearchProductsQuery): ProductPageResult {
        val found = productReadLimitHandler.runSearch {
            productRepository.searchOnSale(
                ProductSearchCondition(
                    keyword = query.keyword,
                    strategy = query.strategy,
                    category = query.category,
                    minPrice = query.minPrice,
                    maxPrice = query.maxPrice,
                    before = query.before,
                    limit = query.size + 1,
                ),
            )
        }
        return ProductPageResult.from(
            found = found,
            size = query.size,
        )
    }
}
