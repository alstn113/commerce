package commerce.order.order.application

import commerce.order.order.application.port.OrderRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/**
 * 미결제 만료 배치. 51 §4-2: PENDING → EXPIRED 조건부 전이. 이미 PAYING이면 false라 건드리지 않습니다.
 * 그래서 "만료로 쿠폰을 푼 뒤 승인이 나는" 일이 없습니다.
 */
@Service
class ExpireUnpaidOrdersService(
    private val orders: OrderRepository,
    private val expiry: OrderExpiryHandler,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val now = clock.instant()
        return orders.expiredPendingIds(now).count { id ->
            runCatching { tx.execute { expiry.expire(id, now) }!! }.getOrElse { log.warn("expire {} failed, next round", id, it); false }
        }
    }
}
