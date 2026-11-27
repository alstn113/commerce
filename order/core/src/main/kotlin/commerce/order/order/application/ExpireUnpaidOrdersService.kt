package commerce.order.order.application

import commerce.order.order.application.port.OrderRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant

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
        return orderRepository.expiredPendingIds(now).count { orderId ->
            expireOne(
                orderId = orderId,
                now = now,
            )
        }
    }

    private fun expireOne(
        orderId: Long,
        now: Instant,
    ): Boolean {
        return runCatching {
            checkNotNull(
                transactionTemplate.execute {
                    orderExpiryHandler.expire(
                        orderId = orderId,
                        now = now,
                    )
                },
            )
        }.getOrElse { exception ->
            log.warn("expire {} failed, next round", orderId, exception)
            false
        }
    }
}
