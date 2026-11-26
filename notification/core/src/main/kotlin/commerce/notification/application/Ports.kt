package commerce.notification.application

import commerce.notification.domain.NotificationStatus
import commerce.notification.domain.OrderEvent
import java.time.Instant

interface InboxRepository {
    /** 처음 보는 사건이면 넣고 true, 이미 받은 사건이면 false. */
    fun insertIfNew(e: OrderEvent, receivedAt: Instant): Boolean
    /** 받은 지 오래된 사건을 최대 limit개 지웁니다. @return 지운 수 */
    fun purge(before: Instant, limit: Int): Int
}

/** @param occurredAt 사건 시각(없으면 기한 없음) */
data class PendingNotification(val id: Long, val userId: Long, val message: String, val attempts: Int, val occurredAt: java.time.Instant? = null, val orderId: Long? = null)
data class NotificationView(val id: Long, val orderId: Long, val type: String, val message: String, val status: String)

interface NotificationRepository {
    fun insert(e: OrderEvent, message: String, now: Instant)
    /** 보낼 차례인 알림(대기 중 + 임대가 끝난 발송 중)을 SKIP LOCKED로 집어 임대를 겁니다. */
    fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<PendingNotification>
    /** 임대가 아직 내 것일 때만 기록하고 true. */
    fun markSent(id: Long, token: String, now: Instant): Boolean
    fun markFailed(id: Long, token: String, status: NotificationStatus, nextAttemptAt: Instant, error: String): Boolean
    fun listByUser(userId: Long): List<NotificationView>
    /** 같은 주문에 이 알림보다 나중에 받은 알림이 있나. 수신은 주문별 순서대로라 ID가 크면 더 새 사건입니다. */
    fun hasNewer(id: Long, orderId: Long): Boolean
    /** 끝난(SENT·DEAD) 알림 중 마지막 시도가 before 이전인 것을 최대 limit개 지웁니다. */
    fun purgeFinished(before: Instant, limit: Int): Int
}

/** 발송 한도. config가 설정 값으로 만듭니다. */
data class DispatchPolicy(val maxAttempts: Int)

/** 문자·푸시 업체. idempotencyKey = 알림 ID라, 업체가 지원하면 재전송이 두 번 발송되지 않습니다. */
interface MessageSenderPort {
    fun send(userId: Long, message: String, idempotencyKey: String)
}
