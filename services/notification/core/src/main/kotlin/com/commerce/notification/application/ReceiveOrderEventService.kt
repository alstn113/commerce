package com.commerce.notification.application

import com.commerce.notification.application.dto.ReceiveOrderEventCommand
import com.commerce.notification.domain.MessageTemplates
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
        // 보관 기한이 지난 이벤트는 수신 기록과 발송 행이 모두 지워졌을 수 있습니다.
        if (event.occurredAt.isBefore(now.minus(NOTIFICATION_RETENTION))) {
            return
        }
        if (!inboxRepository.add(event, now)) {
            log.info("duplicate event {} ignored", event.eventId)
            return
        }
        MessageTemplates.of(event)?.let { message ->
            notificationRepository.insertIfAbsent(event = event, message = message, now = now)
        }
    }
}
