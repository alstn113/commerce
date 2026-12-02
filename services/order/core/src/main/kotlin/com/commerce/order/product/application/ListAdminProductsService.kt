package com.commerce.order.product.application

import com.commerce.order.product.application.dto.AdminProductPageResult
import com.commerce.order.product.application.dto.ListAdminProductsQuery
import org.springframework.stereotype.Service

@Service
class ListAdminProductsService(
    private val productRepository: ProductRepository,
    private val productReadLimitHandler: ProductReadLimitHandler,
) {
    operator fun invoke(query: ListAdminProductsQuery): AdminProductPageResult {
        val found = productReadLimitHandler.runLookup {
            productRepository.findForAdministration(
                status = query.status,
                before = query.before,
                limit = query.size + 1,
            )
        }
        val items = found.take(query.size).map { product ->
            AdminProductPageResult.Item(
                productId = product.id,
                name = product.name,
                category = product.category,
                price = product.price,
                status = product.status,
            )
        }
        return AdminProductPageResult(
            items = items,
            nextBefore = if (found.size > query.size) items.last().productId else null,
        )
    }
}
