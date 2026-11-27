package commerce.notification.infra.persistence

import commerce.notification.application.port.InboxRepository
import commerce.notification.domain.OrderEvent
import commerce.notification.infra.persistence.repository.InboxJpaRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class InboxPersistenceAdapter(private val inbox: InboxJpaRepository) : InboxRepository {
    @Transactional
    override fun insertIfNew(e: OrderEvent, receivedAt: Instant) =
        inbox.insertIgnore(e.eventId, e.orderId, e.type, e.occurredAt, receivedAt) == 1

    @Transactional
    override fun purge(before: Instant, limit: Int) = inbox.purge(before, limit)
}
