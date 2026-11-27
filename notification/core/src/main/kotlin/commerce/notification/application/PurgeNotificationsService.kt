package commerce.notification.application

import commerce.notification.application.port.InboxRepository
import commerce.notification.application.port.NotificationRepository
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/**
 * 정리. 끝난 알림은 사용자 목록에 보이는 기간(90일)만 둡니다.
 * 수신함도 같은 기간: 수신함만 먼저 지우면 늦게 다시 온 사건(오프셋 되감기 등)이 수신함은 통과하고 알림 UNIQUE(event_id)에 걸려
 * 롤백·무한 재시도로 파티션이 멈춥니다. Kafka 보존(7일)보다 훨씬 길어 재전달은 모두 수신함에서 걸러집니다.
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
        val NOTIFICATION_KEEP: Duration = Duration.ofDays(90)
        val INBOX_KEEP: Duration = NOTIFICATION_KEEP
    }
}
