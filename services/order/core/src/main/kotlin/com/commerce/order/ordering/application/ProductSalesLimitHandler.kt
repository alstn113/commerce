package com.commerce.order.ordering.application

import com.commerce.order.ordering.application.exception.ProductSalesBusyException
import com.commerce.order.ordering.application.exception.ProductSalesTimeoutException
import io.github.resilience4j.bulkhead.Bulkhead
import io.github.resilience4j.bulkhead.BulkheadConfig
import io.github.resilience4j.bulkhead.BulkheadFullException
import io.github.resilience4j.bulkhead.BulkheadRegistry
import org.springframework.dao.QueryTimeoutException
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class ProductSalesLimitHandler(productSalesPolicy: ProductSalesPolicy, private val bulkheadRegistry: BulkheadRegistry) {
    private val pageBulkhead = bulkheadOf("product-sales-page", productSalesPolicy.pageConcurrency)
    private val topBulkhead = bulkheadOf("product-sales-top", productSalesPolicy.topConcurrency)

    fun <T> runPage(block: () -> T): T {
        return run(pageBulkhead, block)
    }

    fun <T> runTop(block: () -> T): T {
        return run(topBulkhead, block)
    }

    private fun bulkheadOf(name: String, maxConcurrentCalls: Int): Bulkhead {
        val config = BulkheadConfig
            .custom()
            .maxConcurrentCalls(maxConcurrentCalls)
            .maxWaitDuration(Duration.ZERO)
            .writableStackTraceEnabled(false)
            .build()
        return bulkheadRegistry.bulkhead(name, config)
    }

    private fun <T> run(bulkhead: Bulkhead, block: () -> T): T {
        try {
            return bulkhead.executeSupplier { block() }
        } catch (exception: BulkheadFullException) {
            throw ProductSalesBusyException()
        } catch (exception: QueryTimeoutException) {
            throw ProductSalesTimeoutException(exception)
        }
    }
}
