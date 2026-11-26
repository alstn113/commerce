package commerce.notification.application

import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/**
 * 정리. 수신함은 같은 사건이 다시 올 수 있는 기간(Kafka 보존 7일)보다 길게 두고 지웁니다: 그 전에 지우면 재전달을 새 사건으로 받습니다.
 * 끝난 알림은 사용자 목록에 보이는 기간만 둡니다.
 */
@Service
class PurgeNotificationsService(private val inbox: InboxRepository, private val notifications: NotificationRepository, private val clock: Clock) {
    /** @return 이번에 지운 수(BATCH면 더 남았을 수 있음) */
    operator fun invoke(): Int {
        val now = clock.instant()
        return inbox.purge(now.minus(INBOX_KEEP), BATCH) + notifications.purgeFinished(now.minus(NOTIFICATION_KEEP), BATCH)
    }

    companion object {
        const val BATCH = 1000
        val INBOX_KEEP: Duration = Duration.ofDays(14)
        val NOTIFICATION_KEEP: Duration = Duration.ofDays(90)
    }
}
