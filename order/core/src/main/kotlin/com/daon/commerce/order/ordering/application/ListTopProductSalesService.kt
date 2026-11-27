package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.ordering.application.dto.ProductSaleResult
import com.daon.commerce.order.ordering.application.dto.TopProductSalesQuery
import com.daon.commerce.order.ordering.application.exception.InvalidProductSalesQueryException
import com.daon.commerce.order.ordering.application.port.ProductSalesRepository
import org.springframework.stereotype.Service

@Service
class ListTopProductSalesService(
    private val productSalesRepository: ProductSalesRepository,
    private val productSalesLimitHandler: ProductSalesLimitHandler,
    private val productSalesPolicy: ProductSalesPolicy,
) {
    operator fun invoke(query: TopProductSalesQuery): List<ProductSaleResult> {
        if (!productSalesPolicy.isValidWindow(from = query.from, to = query.to)) {
            throw InvalidProductSalesQueryException()
        }
        if (query.limit !in 1..productSalesPolicy.maxTopLimit) {
            throw InvalidProductSalesQueryException()
        }
        return productSalesLimitHandler.runTop {
            productSalesRepository.findTopSales(
                from = query.from,
                to = query.to,
                limit = query.limit,
            )
        }
    }
}
