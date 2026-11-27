package commerce.order.outbox.infra.persistence.repository

import commerce.order.outbox.infra.persistence.entity.OutboxEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query
import java.time.Instant

// 집기는 상태별 두 쿼리로 ix_status_id만 타게 합니다(OR 하나면 PK를 처음부터 훑음, V4). SKIP LOCKED라 네이티브입니다.
interface OutboxJpaRepository : JpaRepository<OutboxEntity, Long> {
    @NativeQuery("SELECT id FROM outbox WHERE status = 'SENDING' AND lease_until <= :now ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED")
    fun pickExpiredLeases(now: Instant, limit: Int): List<Long>

    @NativeQuery("SELECT id FROM outbox WHERE status = 'PENDING' AND next_attempt_at <= :now ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED")
    fun pickDue(now: Instant, limit: Int): List<Long>

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update OutboxEntity entry set entry.status = 'SENDING', entry.leaseToken = :token, entry.leaseUntil = :until where entry.id in :ids")
    fun lease(ids: List<Long>, token: String, until: Instant): Int

    fun findAllByIdInOrderById(ids: List<Long>): List<OutboxEntity>
}
