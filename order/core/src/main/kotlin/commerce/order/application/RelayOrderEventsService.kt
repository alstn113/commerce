package commerce.order.application

import commerce.order.domain.backoffSeconds
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 사건 릴레이. 쿠폰 릴레이와 같은 임대 구조라 발행 중에 DB 커넥션을 쥐지 않습니다.
 * 키 = orderId라 같은 주문은 같은 파티션 안에서 순서가 지켜지고, 집기가 "같은 주문의 앞 사건이 안 나갔으면 뒤 사건은 안 집음"이라
 * 보내는 순서도 뒤집히지 않습니다. 전달 보장은 "적어도 한 번"이고 받는 쪽이 eventId로 중복을 버립니다.
 */
@Service
class RelayOrderEventsService(
    private val events: OrderEventRepository,
    private val publisher: EventPublishPort,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(limit: Int = 50): Int {
        val token = UUID.randomUUID().toString()
        val rows = tx.execute { val now = clock.instant(); events.claim(limit, now, now.plus(LEASE), token) }!!
        // 한 묶음을 한꺼번에 보내고 응답을 모아 기다립니다(측정: 한 건씩 기다리면 초당 약 100건이 한계).
        // 묶음 안에는 주문마다 사건이 하나뿐이라 동시에 보내도 주문별 순서가 깨지지 않습니다.
        // send() 자체가 실패하면(브로커 메타데이터 없음) 브로커 장애로 보고 나머지는 이번 회차에 보내지 않습니다.
        var brokerDown = false
        val sent = rows.map { row ->
            row to if (brokerDown) Result.failure(IllegalStateException("skipped: broker down"))
            else runCatching { publisher.publish(row.orderId.toString(), row.payload) }.onFailure { brokerDown = true }
        }
        sent.forEach { (row, future) ->
            val ok = future.mapCatching { it.get(5, TimeUnit.SECONDS) }.onFailure { log.warn("event {} publish failed, retry later", row.id, it) }.isSuccess
            if (!ok && row.attempts + 1 >= 10) log.error("ALERT event {} order={} failed {} times; later events of this order are waiting", row.id, row.orderId, row.attempts + 1)
            runCatching {
                tx.execute {
                    if (ok) events.markPublished(row.id, token)
                    else events.retry(row.id, token, clock.instant().plusSeconds(backoffSeconds(row.attempts)))
                }
            }.onFailure { log.warn("event {} record failed, lease will expire and it will be resent", row.id, it) }
        }
        return rows.size
    }
}

/** 오래된 발행 완료 행 정리. 쌓이면 집기 쿼리가 훑을 행이 계속 늘어납니다. */
@Service
class PurgeOrderEventsService(private val events: OrderEventRepository, private val clock: Clock) {
    operator fun invoke(olderThan: Duration = Duration.ofDays(7)) = events.purgePublished(clock.instant().minus(olderThan))
}
