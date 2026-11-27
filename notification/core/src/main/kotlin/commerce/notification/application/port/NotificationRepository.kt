package commerce.notification.application.port

import commerce.notification.application.dto.NotificationView
import commerce.notification.application.dto.PendingNotification
import commerce.notification.domain.NotificationStatus
import commerce.notification.domain.OrderEvent
import java.time.Instant

interface NotificationRepository {
    fun insert(e: OrderEvent, message: String, now: Instant)
    /** 보낼 차례인 알림(대기 중 + 임대가 끝난 발송 중)을 SKIP LOCKED로 집어 임대를 겁니다. */
    fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<PendingNotification>
    /** 임대가 아직 내 것일 때만 기록하고 true. */
    fun markSent(id: Long, token: String, now: Instant): Boolean
    fun markFailed(id: Long, token: String, status: NotificationStatus, nextAttemptAt: Instant, error: String): Boolean
    fun listByUser(userId: Long): List<NotificationView>
    /** 끝난(SENT·DEAD) 알림 중 마지막 시도가 before 이전인 것을 최대 limit개 지웁니다. */
    fun purgeFinished(before: Instant, limit: Int): Int
}
