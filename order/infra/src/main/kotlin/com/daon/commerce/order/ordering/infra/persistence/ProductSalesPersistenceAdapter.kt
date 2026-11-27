package com.daon.commerce.order.ordering.infra.persistence

import com.daon.commerce.order.ordering.application.dto.ProductSaleResult
import com.daon.commerce.order.ordering.application.dto.ProductSalesPageResult
import com.daon.commerce.order.ordering.application.port.ProductSalesRepository
import com.daon.commerce.order.ordering.domain.ProductSalesCursor
import com.daon.commerce.order.ordering.infra.persistence.repository.ProductSalesQueryRepository
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional(readOnly = true)
class ProductSalesPersistenceAdapter(private val productSalesQueryRepository: ProductSalesQueryRepository) :
    ProductSalesRepository {
    override fun findSalesPage(
        from: Instant,
        to: Instant,
        cursor: ProductSalesCursor?,
        pageOrders: Int,
    ): ProductSalesPageResult {
        val attempts = productSalesQueryRepository.findApprovedAttempts(
            from = from,
            to = to,
            cursor = cursor,
            limit = pageOrders,
        )
        if (attempts.isEmpty()) {
            return ProductSalesPageResult(
                items = emptyList(),
                nextCursor = null,
            )
        }
        return ProductSalesPageResult(
            items = productSalesQueryRepository.sumActiveUnits(attempts.map { attempt -> attempt.attemptId }),
            nextCursor = if (attempts.size == pageOrders) attempts.last().encode() else null,
        )
    }

    override fun findTopSales(
        from: Instant,
        to: Instant,
        limit: Int,
    ): List<ProductSaleResult> {
        return productSalesQueryRepository.findTopActiveUnits(
            from = from,
            to = to,
            limit = limit,
        )
    }
}
