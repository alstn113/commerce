package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.exception.ProductReadBusyException
import com.daon.commerce.order.product.application.exception.ProductReadTimeoutException
import org.springframework.dao.QueryTimeoutException
import org.springframework.stereotype.Component
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.Semaphore

@Component
class ProductReadLimitHandler(productReadPolicy: ProductReadPolicy, transactionManager: PlatformTransactionManager) {
    private val lookupSlots = Semaphore(productReadPolicy.lookupConcurrency)
    private val scanSlots = Semaphore(productReadPolicy.scanConcurrency)
    private val searchSlots = Semaphore(productReadPolicy.searchConcurrency)
    private val displaySlots = Semaphore(productReadPolicy.displayConcurrency)
    private val snapshotTransaction = TransactionTemplate(transactionManager).apply {
        isReadOnly = true
        isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
    }

    fun <T : Any> runLookup(block: () -> T): T {
        return run(lookupSlots, block)
    }

    fun <T : Any> runScan(block: () -> T): T {
        return run(scanSlots, block)
    }

    fun <T : Any> runSearch(block: () -> T): T {
        return run(searchSlots, block)
    }

    fun <T : Any> runDisplayLookup(block: () -> T): T {
        return run(displaySlots, block)
    }

    private fun <T : Any> run(slots: Semaphore, block: () -> T): T {
        if (!slots.tryAcquire()) {
            throw ProductReadBusyException()
        }
        try {
            return checkNotNull(snapshotTransaction.execute { block() })
        } catch (exception: QueryTimeoutException) {
            throw ProductReadTimeoutException(exception)
        } catch (exception: CannotCreateTransactionException) {
            throw ProductReadTimeoutException(exception)
        } finally {
            slots.release()
        }
    }
}
