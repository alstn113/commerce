package com.daon.commerce.notification.infra.persistence

import com.daon.commerce.notification.application.port.InboxRepository
import com.daon.commerce.notification.domain.OrderEvent
import com.daon.commerce.notification.infra.persistence.repository.InboxJpaRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class InboxPersistenceAdapter(private val inboxJpaRepository: InboxJpaRepository) : InboxRepository {
    @Transactional
    override fun add(
        event: OrderEvent,
        receivedAt: Instant,
    ): Boolean {
        val inserted = inboxJpaRepository.insertIgnore(
            eventId = event.eventId,
            orderId = event.orderId,
            type = event.type,
            occurredAt = event.occurredAt,
            receivedAt = receivedAt,
        )
        return inserted == 1
    }

    @Transactional
    override fun purge(
        before: Instant,
        limit: Int,
    ): Int {
        return inboxJpaRepository.purge(before, limit)
    }
}
