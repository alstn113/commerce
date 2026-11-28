package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.exception.ExhibitionStoreUnavailableException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionException
import org.springframework.transaction.support.TransactionTemplate

@Component
class ExhibitionWriteHandler(transactionManager: PlatformTransactionManager) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val transactionTemplate = TransactionTemplate(transactionManager)

    fun <T : Any> inTransaction(block: () -> T): T {
        return guarded { checkNotNull(transactionTemplate.execute { block() }) }
    }

    fun <T : Any> inTransactionOrNull(block: () -> T?): T? {
        return guarded { transactionTemplate.execute { block() } }
    }

    fun <T> guarded(block: () -> T): T {
        try {
            return block()
        } catch (exception: DataAccessException) {
            log.warn("display store failed: {}", exception.javaClass.simpleName)
            throw ExhibitionStoreUnavailableException("display store is unavailable", exception)
        } catch (exception: TransactionException) {
            log.warn("display store transaction failed: {}", exception.javaClass.simpleName)
            throw ExhibitionStoreUnavailableException("display store is unavailable", exception)
        }
    }
}
