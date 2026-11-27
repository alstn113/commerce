package commerce.notification.application

import commerce.notification.application.port.InboxRepository
import commerce.notification.application.port.NotificationRepository
import commerce.notification.domain.MessageTemplates
import commerce.notification.domain.OrderEvent
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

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
