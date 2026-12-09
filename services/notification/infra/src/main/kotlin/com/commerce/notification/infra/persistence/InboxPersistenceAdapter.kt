package com.commerce.notification.infra.persistence

import com.commerce.notification.application.InboxRepository
import com.commerce.notification.domain.OrderEvent
import com.commerce.notification.infra.persistence.repository.InboxJpaRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class InboxPersistenceAdapter(private val inboxJpaRepository: InboxJpaRepository) : InboxRepository {
    @Transactional
    override fun add(event: OrderEvent, receivedAt: Instant): Boolean {
        val inserted = inboxJpaRepository.insertIgnore(
            eventId = event.eventId,
            orderId = event.orderId,
            eventType = event.type,
            occurredAt = event.occurredAt,
            receivedAt = receivedAt,
        )
        return inserted == 1
    }

    @Transactional
    override fun purge(before: Instant, limit: Int): Int {
        return inboxJpaRepository.purge(before, limit)
    }
}
