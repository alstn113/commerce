package commerce.notification.infra.persistence.repository

import commerce.notification.infra.persistence.entity.InboxEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface InboxJpaRepository : JpaRepository<InboxEntity, String> {
    // JPA에서 UNIQUE 위반을 잡으면 트랜잭션이 rollback-only가 되므로, 중복은 예외 대신 0행으로 받습니다.
    @Modifying
    @Query(
        nativeQuery = true,
        value = "INSERT IGNORE INTO inbox(event_id, order_id, type, occurred_at, received_at) VALUES (:eventId, :orderId, :type, :occurredAt, :receivedAt)",
    )
    fun insertIgnore(eventId: String, orderId: Long, type: String, occurredAt: Instant, receivedAt: Instant): Int

    @Modifying
    @Query(nativeQuery = true, value = "DELETE FROM inbox WHERE received_at < :before LIMIT :limit")
    fun purge(before: Instant, limit: Int): Int
}
