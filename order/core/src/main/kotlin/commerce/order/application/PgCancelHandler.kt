package commerce.order.application

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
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
 * 토스 취소는 모두 여기를 거칩니다(부분 취소 cancel:{unitId}, 전액 취소 void:{attemptId}). 부르는 쪽은 두 트랜잭션으로 나눕니다.
 * 1) 첫 트랜잭션에서 [record]하고 커밋: 토스 호출 전에 "보낸다"는 기록이 남음(뒤가 롤백돼도)
 * 2) 둘째 트랜잭션에서 주문 행을 다시 잠그고 [send]: 저장된 금액·사유 그대로라 같은 키에 다른 본문이 나가지 않음
 * 첫 전송 뒤 14일이 지났으면 보내지 않습니다: 토스 멱등키는 15일 유효라, 만료 뒤 재전송은 새 환불이 될 수 있음.
 * 한 트랜잭션 안에서 REQUIRES_NEW로 기록하면 취소 하나가 커넥션을 둘 쥐어, 동시 취소가 풀 크기만큼 오면 모두 서로를 기다립니다.
 * 같은 결제의 취소는 부르는 쪽이 주문 행 잠금 아래에서 send하므로 한 번에 하나씩 나갑니다.
 */
@Component
class PgCancelHandler(
    private val requests: PgCancelRequestRepository,
    private val pg: PaymentGatewayPort,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 처음이면 저장하고, 이미 있으면 처음 저장한 요청을 돌려줍니다. */
    fun record(key: String, attemptId: String, paymentKey: String, amount: Long, reason: String): PgCancelRequest =
        requests.recordIfAbsent(PgCancelRequest(key, attemptId, paymentKey, amount, reason, clock.instant()))

    fun send(r: PgCancelRequest) {
        if (r.firstSentAt.isBefore(clock.instant().minus(SAFE_RETRY))) {
            log.error("ALERT cancel {} first sent at {}: idempotency key may have expired, not resending (check PG cancels)", r.key, r.firstSentAt)
            throw ApiException(409, "CANCEL_NEEDS_REVIEW")
        }
        pg.cancel(r.paymentKey, r.reason, r.amount, r.key)
        requests.markDone(r.key, clock.instant())
    }

    companion object {
        /** 토스 멱등키 유효 15일보다 하루 짧게 */
        val SAFE_RETRY: Duration = Duration.ofDays(14)
    }
}
