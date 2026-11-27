package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.ordering.application.exception.ProductSalesBusyException
import com.daon.commerce.order.ordering.application.exception.ProductSalesTimeoutException
import org.springframework.dao.QueryTimeoutException
import org.springframework.stereotype.Component
import java.util.concurrent.Semaphore

@Component
class ProductSalesLimitHandler(productSalesPolicy: ProductSalesPolicy) {
    private val pageSlots = Semaphore(productSalesPolicy.pageConcurrency)
    private val topSlots = Semaphore(productSalesPolicy.topConcurrency)

    fun <T> runPage(block: () -> T): T {
        return run(pageSlots, block)
    }

    fun <T> runTop(block: () -> T): T {
        return run(topSlots, block)
    }

    private fun <T> run(
        slots: Semaphore,
        block: () -> T,
    ): T {
        if (!slots.tryAcquire()) {
            throw ProductSalesBusyException()
        }
        try {
            return block()
        } catch (exception: QueryTimeoutException) {
            throw ProductSalesTimeoutException(exception)
        } finally {
            slots.release()
        }
    }
}
