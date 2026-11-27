package commerce.order.outbox.application

import commerce.order.order.application.port.OrderRepository
import commerce.order.outbox.application.dto.OutboxRow
import commerce.order.outbox.application.port.CouponOutboxRepository
import commerce.order.outbox.application.port.CouponPort
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.CouponReply
import commerce.order.outbox.domain.OrderEventType
import commerce.order.outbox.domain.RejectKind
import commerce.order.outbox.domain.backoffSeconds
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.util.UUID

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
        // 425(확정 대기)·장애는 기다리면 풀리므로 FAILED로 닫지 않습니다. 대신 오래 걸리면 사람이 보게 경보를 남깁니다:
        // 해제가 끝나지 않으면 그 주문은 "시도 진행 중"에 갇혀 다시 결제할 수 없습니다.
        if (row.attempts + 1 >= ALERT_AFTER) log.error("ALERT outbox {} {} order={} usage={} retried {} times: {}", row.id, row.command?.name, row.orderId, row.usageId, row.attempts + 1, why)
        outbox.retry(row.id, token, now.plusSeconds(backoffSeconds(row.attempts)), why.take(200))
    }

    companion object {
        /** 백오프 최대 60초라 10번째 재시도는 처음부터 대략 5~10분 뒤 */
        const val ALERT_AFTER = 10
    }
}
