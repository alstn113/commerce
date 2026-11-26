package commerce.notification.application

import commerce.notification.domain.MessageTemplates
import commerce.notification.domain.NotificationStatus
import commerce.notification.domain.OrderEvent
import commerce.notification.domain.RetryPolicy
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

interface InboxRepository {
    /** 처음 보는 사건이면 넣고 true, 이미 받은 사건이면 false. */
    fun insertIfNew(e: OrderEvent, receivedAt: Instant): Boolean
}

data class PendingNotification(val id: Long, val userId: Long, val message: String, val attempts: Int)
data class NotificationView(val id: Long, val orderId: Long, val type: String, val message: String, val status: String)

interface NotificationRepository {
    fun insert(e: OrderEvent, message: String, now: Instant)
    /** 보낼 차례인 알림(대기 중 + 임대가 끝난 발송 중)을 SKIP LOCKED로 집어 임대를 겁니다. */
    fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<PendingNotification>
    fun markSent(id: Long, token: String, now: Instant)
    fun markFailed(id: Long, token: String, status: NotificationStatus, nextAttemptAt: Instant, error: String)
    fun listByUser(userId: Long): List<NotificationView>
}

/** 문자·푸시 업체. idempotencyKey = 알림 ID라, 업체가 지원하면 재전송이 두 번 발송되지 않습니다. */
interface MessageSenderPort {
    fun send(userId: Long, message: String, idempotencyKey: String)
}

/**
 * 사건 받기: inbox(중복 제거) + 보낼 알림을 한 트랜잭션에. 업체 호출은 여기서 하지 않습니다(업체가 느려도 소비가 밀리지 않게).
 * 호출한 쪽(Kafka 소비자)은 이 트랜잭션이 커밋된 뒤에만 오프셋을 넘깁니다.
 */
@Service
class ReceiveOrderEventService(private val inbox: InboxRepository, private val notifications: NotificationRepository, private val clock: Clock) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    operator fun invoke(e: OrderEvent) {
        val now = clock.instant()
        if (!inbox.insertIfNew(e, now)) return log.info("duplicate event {} ignored", e.eventId)
        MessageTemplates.of(e)?.let { notifications.insert(e, it, now) }
    }
}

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
    @Value("\${notification.max-attempts}") private val maxAttempts: Int,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(limit: Int = 50): Int {
        val token = UUID.randomUUID().toString()
        val rows = tx.execute { val now = clock.instant(); notifications.claim(limit, now, now.plus(LEASE), token) }!!
        rows.forEach { n ->
            val error = try { sender.send(n.userId, n.message, "notification-${n.id}"); null } catch (e: Exception) { e.message ?: "error" }
            val now = clock.instant()
            if (error == null) return@forEach notifications.markSent(n.id, token, now)
            val next = RetryPolicy.afterFailure(n.attempts, maxAttempts)
            if (next == NotificationStatus.DEAD) log.error("ALERT notification {} dead after {} attempts: {}", n.id, n.attempts + 1, error)
            notifications.markFailed(n.id, token, next, now.plus(RetryPolicy.backoff(n.attempts)), error.take(200))
        }
        return rows.size
    }

    companion object { val LEASE: Duration = Duration.ofSeconds(30) }
}

@Service
class ListNotificationsService(private val notifications: NotificationRepository) {
    operator fun invoke(userId: Long) = notifications.listByUser(userId)
}
