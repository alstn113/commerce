package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.exception.ProductReadBusyException
import com.daon.commerce.order.product.application.exception.ProductReadTimeoutException
import org.springframework.dao.QueryTimeoutException
import org.springframework.stereotype.Component
import java.util.concurrent.Semaphore

@Component
class ProductReadLimitHandler(productReadPolicy: ProductReadPolicy) {
    private val lookupSlots = Semaphore(productReadPolicy.lookupConcurrency)
    private val scanSlots = Semaphore(productReadPolicy.scanConcurrency)
    private val searchSlots = Semaphore(productReadPolicy.searchConcurrency)

    fun <T> runLookup(block: () -> T): T {
        return run(lookupSlots, block)
    }

    fun <T> runScan(block: () -> T): T {
        return run(scanSlots, block)
    }

    fun <T> runSearch(block: () -> T): T {
        return run(searchSlots, block)
    }

    private fun <T> run(
        slots: Semaphore,
        block: () -> T,
    ): T {
        if (!slots.tryAcquire()) {
            throw ProductReadBusyException()
        }
        try {
            return block()
        } catch (exception: QueryTimeoutException) {
            throw ProductReadTimeoutException(exception)
        } finally {
            slots.release()
        }
    }
}
