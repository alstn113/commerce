package commerce.notification.application.dto

/** @param occurredAt 사건 시각(없으면 기한 없음) */
data class PendingNotification(val id: Long, val userId: Long, val message: String, val attempts: Int, val occurredAt: java.time.Instant? = null)
