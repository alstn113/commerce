package commerce.notification.infra.persistence

import commerce.notification.application.port.InboxRepository
import commerce.notification.domain.OrderEvent
import commerce.notification.infra.persistence.repository.InboxJpaRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class InboxPersistenceAdapter(private val inboxJpaRepository: InboxJpaRepository) : InboxRepository {
    @Transactional
    override fun insertIfNew(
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
