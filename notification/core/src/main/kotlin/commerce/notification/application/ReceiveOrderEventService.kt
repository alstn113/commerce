package commerce.notification.application

import commerce.notification.application.dto.ReceiveOrderEventCommand
import commerce.notification.application.port.InboxRepository
import commerce.notification.application.port.NotificationRepository
import commerce.notification.domain.MessageTemplates
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ReceiveOrderEventService(
    private val inboxRepository: InboxRepository,
    private val notificationRepository: NotificationRepository,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    operator fun invoke(command: ReceiveOrderEventCommand) {
        val event = command.toOrderEvent()
        val now = clock.instant()
        if (!inboxRepository.insertIfNew(event, now)) {
            log.info("duplicate event {} ignored", event.eventId)
            return
        }
        MessageTemplates.of(event)?.let { message ->
            notificationRepository.insert(event = event, message = message, now = now)
        }
    }
}
