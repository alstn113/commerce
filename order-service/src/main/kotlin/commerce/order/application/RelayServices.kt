package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.CouponCommand
import commerce.order.domain.CouponReply
import commerce.order.domain.OrderEventType
import commerce.order.domain.RejectKind
import commerce.order.domain.backoffSeconds
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 쿠폰 명령 릴레이. 세 단계로 나눠 **HTTP를 보내는 동안 DB 커넥션을 쥐지 않습니다.**
 *   ① 집기: 짧은 트랜잭션에서 SKIP LOCKED로 행을 잡아 임대 토큰·기한을 적고 커밋
 *   ② 보내기: 커넥션 없이 쿠폰 서비스로
 *   ③ 기록: 행마다 트랜잭션. 임대 토큰이 아직 내 것일 때만 결과와 주문 쪽 후속 처리를 커밋
 * 보내다 죽은 작업자의 행은 임대 기한이 지나면 다시 집힙니다. 쿠폰 명령은 멱등이라 다시 보내도 같은 답입니다.
 */
@Service
class RelayCouponCommandsService(
    private val outbox: CouponOutboxRepository,
    private val coupon: CouponPort,
    private val orders: OrderRepository,
    private val attempts: PaymentAttemptRepository,
    private val events: OrderEventRecorder,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** @return 이번에 집은 행 수 */
    operator fun invoke(limit: Int = 20): Int {
        val token = UUID.randomUUID().toString()
        val rows = tx.execute { val now = clock.instant(); outbox.claim(limit, now, now.plus(LEASE), token) }!!
        rows.forEach { row ->
            val command = row.command ?: return@forEach unreadable(row, token)
            val reply = try {
                coupon.send(row.usageId, command)
            } catch (e: Exception) {
                log.warn("outbox {} unexpected error, retry later", row.id, e)
                CouponReply.RetryLater("error ${e.javaClass.simpleName}")
            }
            runCatching { tx.execute { record(row, command, token, reply) } }
                .onFailure { log.warn("outbox {} record failed, lease will expire and it will be resent", row.id, it) }
        }
        return rows.size
    }

    private fun unreadable(row: OutboxRow, token: String) {
        log.error("ALERT outbox {} unreadable order={} usage={}: {}", row.id, row.orderId, row.usageId, row.unreadable)
        runCatching { tx.execute { outbox.finish(row.id, token, done = false, result = "UNREADABLE ${row.unreadable}") } }
    }

    private fun record(row: OutboxRow, command: CouponCommand, token: String, reply: CouponReply) {
        val now = clock.instant()
        when (reply) {
            is CouponReply.Done -> {
                if (!outbox.finish(row.id, token, done = true, result = "OK ${reply.result ?: ""}")) return
                when (command) {
                    is CouponCommand.Release -> attempts.moveByUsage(row.usageId, AttemptStatus.RELEASING, AttemptStatus.CLOSED, now)
                    is CouponCommand.Restore -> {
                        orders.setCouponResult(row.orderId, reply.result)
                        if (reply.result == "COMPENSATED") {
                            events.record(row.orderId, OrderEventType.COUPON_COMPENSATED,
                                mapOf("couponId" to reply.compensationCouponId, "expiresAt" to reply.expiresAt))
                        }
                    }
                    is CouponCommand.Confirm -> {}
                }
            }
            // 425(확정 결과가 아직 없음, 51 §3-4)·일시 장애: 같은 내용으로 나중에 다시
            is CouponReply.RetryLater -> retry(row, token, reply.why, now)
            is CouponReply.Rejected -> {
                if (!outbox.finish(row.id, token, done = false, result = "${reply.reason} ${reply.detail}")) return
                if (command is CouponCommand.Confirm && reply.kind == RejectKind.UNPROCESSABLE) {
                    // 51 §4-3: 승인은 됐는데 쿠폰 확정이 422(금액 불일치·같은 순번 다른 본문) = 주문 서비스 버그 신호. 이행을 멈추고 승인 취소로.
                    orders.hold(row.orderId)
                } else if (command is CouponCommand.Release) {
                    // 해제가 거절되면 시도가 RELEASING에 갇힙니다. 사람이 볼 종단 상태로 옮겨 "왜 결제가 안 되나"가 보이게 합니다.
                    attempts.moveByUsage(row.usageId, AttemptStatus.RELEASING, AttemptStatus.MANUAL_REVIEW, now)
                }
                log.error("ALERT outbox {} rejected order={} usage={} {} {}", command.name, row.orderId, row.usageId, reply.reason, reply.detail)
            }
        }
    }

    private fun retry(row: OutboxRow, token: String, why: String, now: Instant) {
        outbox.retry(row.id, token, now.plusSeconds(backoffSeconds(row.attempts)), why.take(200))
    }
}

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
