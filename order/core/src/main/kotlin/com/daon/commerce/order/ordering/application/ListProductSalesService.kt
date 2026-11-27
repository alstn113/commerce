package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.ordering.application.dto.ProductSalesPageResult
import com.daon.commerce.order.ordering.application.dto.ProductSalesQuery
import com.daon.commerce.order.ordering.application.exception.InvalidProductSalesQueryException
import com.daon.commerce.order.ordering.application.port.ProductSalesRepository
import com.daon.commerce.order.ordering.domain.ProductSalesCursor
import org.springframework.stereotype.Service

@Service
class ListProductSalesService(
    private val productSalesRepository: ProductSalesRepository,
    private val productSalesLimitHandler: ProductSalesLimitHandler,
    private val productSalesPolicy: ProductSalesPolicy,
) {
    operator fun invoke(query: ProductSalesQuery): ProductSalesPageResult {
        if (!productSalesPolicy.isValidWindow(from = query.from, to = query.to)) {
            throw InvalidProductSalesQueryException()
        }
        val pageOrders = query.pageOrders ?: productSalesPolicy.defaultPageOrders
        if (pageOrders !in 1..productSalesPolicy.maxPageOrders) {
            throw InvalidProductSalesQueryException()
        }
        val cursor = parseCursor(query.cursor)
        return productSalesLimitHandler.runPage {
            productSalesRepository.findSalesPage(
                from = query.from,
                to = query.to,
                cursor = cursor,
                pageOrders = pageOrders,
            )
        }
    }

    private fun parseCursor(text: String?): ProductSalesCursor? {
        if (text == null) {
            return null
        }
        return ProductSalesCursor.parse(text) ?: throw InvalidProductSalesQueryException()
    }
}
