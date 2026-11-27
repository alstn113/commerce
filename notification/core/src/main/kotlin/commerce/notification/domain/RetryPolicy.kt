package commerce.notification.domain

import java.time.Duration

/** 발송 실패 뒤 다음 상태: 한도를 넘으면 DEAD(사람이 보는 실패함), 아니면 지수 백오프로 다시. */
object RetryPolicy {
    fun afterFailure(attemptsSoFar: Int, maxAttempts: Int): NotificationStatus =
        if (attemptsSoFar + 1 >= maxAttempts) NotificationStatus.DEAD else NotificationStatus.PENDING

    fun backoff(attemptsSoFar: Int): Duration = Duration.ofSeconds(1L shl minOf(attemptsSoFar, 6))
}
