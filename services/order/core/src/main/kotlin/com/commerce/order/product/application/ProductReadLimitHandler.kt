package com.commerce.order.product.application

import com.commerce.order.product.application.exception.ProductReadBusyException
import com.commerce.order.product.application.exception.ProductReadTimeoutException
import io.github.resilience4j.bulkhead.Bulkhead
import io.github.resilience4j.bulkhead.BulkheadConfig
import io.github.resilience4j.bulkhead.BulkheadFullException
import io.github.resilience4j.bulkhead.BulkheadRegistry
import org.springframework.dao.QueryTimeoutException
import org.springframework.stereotype.Component
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration

@Component
class ProductReadLimitHandler(
    productReadPolicy: ProductReadPolicy,
    transactionManager: PlatformTransactionManager,
    private val bulkheadRegistry: BulkheadRegistry,
) {
    private val lookupBulkhead = bulkheadOf("product-read-lookup", productReadPolicy.lookupConcurrency)
    private val scanBulkhead = bulkheadOf("product-read-scan", productReadPolicy.scanConcurrency)
    private val searchBulkhead = bulkheadOf("product-read-search", productReadPolicy.searchConcurrency)
    private val displayBulkhead = bulkheadOf("product-read-display", productReadPolicy.displayConcurrency)
    private val snapshotTransaction = TransactionTemplate(transactionManager).apply {
        isReadOnly = true
        isolationLevel = TransactionDefinition.ISOLATION_REPEATABLE_READ
    }

    fun <T : Any> runLookup(block: () -> T): T {
        return run(lookupBulkhead, block)
    }

    fun <T : Any> runScan(block: () -> T): T {
        return run(scanBulkhead, block)
    }

    fun <T : Any> runSearch(block: () -> T): T {
        return run(searchBulkhead, block)
    }

    fun <T : Any> runDisplayLookup(block: () -> T): T {
        return run(displayBulkhead, block)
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

    private fun <T : Any> run(bulkhead: Bulkhead, block: () -> T): T {
        try {
            return bulkhead.executeSupplier { checkNotNull(snapshotTransaction.execute { block() }) }
        } catch (exception: BulkheadFullException) {
            throw ProductReadBusyException()
        } catch (exception: QueryTimeoutException) {
            throw ProductReadTimeoutException(exception)
        } catch (exception: CannotCreateTransactionException) {
            throw ProductReadTimeoutException(exception)
        }
    }
}
