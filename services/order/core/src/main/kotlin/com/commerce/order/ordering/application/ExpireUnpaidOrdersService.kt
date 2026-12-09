package com.commerce.order.ordering.application

import com.commerce.order.ordering.domain.OrderStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

@Service
class ExpireUnpaidOrdersService(
    private val orderRepository: OrderRepository,
    private val orderExpiryHandler: OrderExpiryHandler,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val now = clock.instant()
        val pending = orderRepository.findExpiredPendingIds(now, BATCH_SIZE)
        val paying = orderRepository.findExpiredPayingIds(now, BATCH_SIZE)
        return (paying + pending).count { orderId -> expireOne(orderId) }
    }

    private fun expireOne(orderId: Long): Boolean {
        try {
            return checkNotNull(
                transactionTemplate.execute {
                    val order = orderRepository.lock(orderId) ?: return@execute false
                    val now = clock.instant()
                    if (order.status == OrderStatus.PAYING) {
                        orderExpiryHandler.expirePaying(order, now)
                    } else {
                        orderExpiryHandler.expire(orderId, now)
                    }
                },
            )
        } catch (exception: Exception) {
            log.warn("expire {} failed, next round", orderId, exception)
            return false
        }
    }

    companion object {
        const val BATCH_SIZE = 500
    }
}
