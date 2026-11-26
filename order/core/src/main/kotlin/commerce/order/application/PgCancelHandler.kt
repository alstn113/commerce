package commerce.order.application

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant

data class PgCancelRequest(val key: String, val attemptId: String, val paymentKey: String, val amount: Long, val reason: String, val firstSentAt: Instant)

interface PgCancelRequestRepository {
    /** 처음이면 저장하고 그대로, 이미 있으면 저장된 요청(첫 금액·사유·시각)을 돌려줍니다. */
    fun recordIfAbsent(r: PgCancelRequest): PgCancelRequest
    fun markDone(key: String, now: Instant)
}

/**
 * 토스 취소는 모두 여기를 거칩니다(부분 취소 cancel:{unitId}, 전액 취소 void:{attemptId}).
 * 1) 요청을 토스 호출 전에 별도 트랜잭션으로 커밋: 부르는 쪽이 롤백돼도 "보냈다"는 기록이 남음
 * 2) 다시 보낼 때는 저장된 금액·사유 그대로: 같은 키에 다른 본문이 나가지 않음
 * 3) 첫 전송 뒤 14일이 지났으면 보내지 않음: 토스 멱등키는 15일 유효라, 만료 뒤 재전송은 새 환불이 될 수 있음
 * 같은 결제의 취소는 부르는 쪽이 주문 행 잠금 아래에서 부르므로 한 번에 하나씩 나갑니다.
 */
@Component
class PgCancelHandler(
    private val requests: PgCancelRequestRepository,
    private val pg: PaymentGatewayPort,
    private val clock: Clock,
    txManager: PlatformTransactionManager,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val newTx = TransactionTemplate(txManager).apply { propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW }

    fun cancel(key: String, attemptId: String, paymentKey: String, amount: Long, reason: String) {
        val now = clock.instant()
        val r = newTx.execute { requests.recordIfAbsent(PgCancelRequest(key, attemptId, paymentKey, amount, reason, now)) }!!
        if (r.firstSentAt.isBefore(now.minus(SAFE_RETRY))) {
            log.error("ALERT cancel {} first sent at {}: idempotency key may have expired, not resending (check PG cancels)", key, r.firstSentAt)
            throw ApiException(409, "CANCEL_NEEDS_REVIEW")
        }
        pg.cancel(r.paymentKey, r.reason, r.amount, r.key)
        newTx.execute { requests.markDone(key, clock.instant()) }
    }

    companion object {
        /** 토스 멱등키 유효 15일보다 하루 짧게 */
        val SAFE_RETRY: Duration = Duration.ofDays(14)
    }
}
