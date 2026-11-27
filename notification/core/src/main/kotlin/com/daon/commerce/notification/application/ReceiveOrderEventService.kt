package com.daon.commerce.notification.application

import com.daon.commerce.notification.application.dto.ReceiveOrderEventCommand
import com.daon.commerce.notification.application.port.InboxRepository
import com.daon.commerce.notification.application.port.NotificationRepository
import com.daon.commerce.notification.domain.MessageTemplates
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
        if (!inboxRepository.add(event, now)) {
            log.info("duplicate event {} ignored", event.eventId)
            return
        }
        MessageTemplates.of(event)?.let { message ->
            notificationRepository.insert(event = event, message = message, now = now)
        }
    }
}
