package commerce.notification.application

import commerce.notification.domain.NotificationStatus
import commerce.notification.domain.RetryPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.util.UUID

/**
 * 발송: 집기(임대) → 업체 호출(커넥션 없이) → 기록. 실패하면 백오프 재시도, 한도를 넘으면 DEAD.
 * DEAD는 "보낼 수 없는 알림"의 실패함이고, Kafka DLT는 "읽을 수 없는 메시지"의 실패함입니다.
 */
@Service
class DispatchNotificationsService(
    private val notifications: NotificationRepository,
    private val sender: MessageSenderPort,
    private val clock: Clock,
    private val tx: TransactionTemplate,
    private val policy: DispatchPolicy,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(limit: Int = 50): Int {
        val token = UUID.randomUUID().toString()
        val leaseUntil = clock.instant().plus(LEASE)
        val rows = tx.execute { notifications.claim(limit, clock.instant(), leaseUntil, token) }!!
        for (n in rows) {
            // 임대는 묶음 전체에 하나입니다. 남은 임대가 발송 한 번 시간보다 짧으면 멈춥니다: 남은 행은 기한이 지나면
            // 다른 인스턴스가 집는데, 그 뒤에 내가 보내면 같은 알림이 두 번 나갑니다.
            if (clock.instant().plus(SEND_TIMEOUT).isAfter(leaseUntil)) break
            // 알림은 순서를 보장하지 않는 채널입니다(FCM·SMS도 순서 보장 없음). 대신 너무 늦은 알림은 보내지 않습니다:
            // 업체 장애로 30분 뒤에 "결제 완료"가 가면 그사이 취소된 주문과 엇갈려 혼란만 줍니다(Uber RAMEN TTL, LinkedIn ATC 만료 폐기).
            if (n.occurredAt != null && n.occurredAt.plus(TTL).isBefore(clock.instant())) {
                log.warn("notification {} dropped: {} old, not sent", n.id, Duration.between(n.occurredAt, clock.instant()))
                notifications.markFailed(n.id, token, NotificationStatus.DEAD, clock.instant(), "STALE")
                continue
            }
            // 같은 주문에 더 새 알림이 이미 있으면 앞 알림은 보내지 않습니다(재시도 중인 "결제 완료"가 "취소" 뒤에 늦게 가지 않게).
            // 업체가 순서를 보장하지 않으므로 완전한 순서는 못 지키지만, 앞 알림이 늦게 가는 역전은 막습니다(Uber RAMEN "최신만", LinkedIn ATC).
            if (n.orderId != null && notifications.hasNewer(n.id, n.orderId)) {
                log.info("notification {} superseded by a newer one for order {}, not sent", n.id, n.orderId)
                notifications.markFailed(n.id, token, NotificationStatus.DEAD, clock.instant(), "SUPERSEDED")
                continue
            }
            val error = try { sender.send(n.userId, n.message, "notification-${n.id}"); null } catch (e: Exception) { e.message ?: "error" }
            val now = clock.instant()
            val recorded = if (error == null) {
                notifications.markSent(n.id, token, now)
            } else {
                val next = RetryPolicy.afterFailure(n.attempts, policy.maxAttempts)
                if (next == NotificationStatus.DEAD) log.error("ALERT notification {} dead after {} attempts: {}", n.id, n.attempts + 1, error)
                notifications.markFailed(n.id, token, next, now.plus(RetryPolicy.backoff(n.attempts)), error.take(200))
            }
            if (!recorded) log.warn("notification {} lease lost before recording (sent={}): another dispatcher may send it again", n.id, error == null)
        }
        return rows.size
    }

    companion object {
        val LEASE: Duration = Duration.ofSeconds(30)
        /** 실제 업체 어댑터의 요청 제한 시간은 이 값 이하여야 합니다(임대 안에서 끝나게). */
        val SEND_TIMEOUT: Duration = Duration.ofSeconds(5)
        /** 사건 뒤 이만큼 지나도 못 보냈으면 버림 */
        val TTL: Duration = Duration.ofMinutes(30)
    }
}
