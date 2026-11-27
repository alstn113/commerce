package commerce.order.outbox.infra.persistence.repository

import commerce.order.outbox.infra.persistence.entity.OrderEventEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query
import java.time.Instant

// 같은 주문에 아직 발행 안 된 앞 사건이 있으면 뒤 사건은 집지 않습니다(주문별 순서). 상태별 두 쿼리(ix_status_id). SKIP LOCKED라 네이티브입니다.
interface OrderEventJpaRepository : JpaRepository<OrderEventEntity, Long> {
    @NativeQuery(
        """
        SELECT e.* FROM order_events e
        WHERE e.status = 'SENDING' AND e.lease_until <= :now
          AND NOT EXISTS (SELECT 1 FROM order_events p WHERE p.order_id = e.order_id AND p.id < e.id AND p.status <> 'PUBLISHED')
        ORDER BY e.id LIMIT :limit FOR UPDATE SKIP LOCKED
        """,
    )
    fun pickExpiredLeases(now: Instant, limit: Int): List<OrderEventEntity>

    @NativeQuery(
        """
        SELECT e.* FROM order_events e
        WHERE e.status = 'PENDING' AND e.next_attempt_at <= :now
          AND NOT EXISTS (SELECT 1 FROM order_events p WHERE p.order_id = e.order_id AND p.id < e.id AND p.status <> 'PUBLISHED')
        ORDER BY e.id LIMIT :limit FOR UPDATE SKIP LOCKED
        """,
    )
    fun pickDue(now: Instant, limit: Int): List<OrderEventEntity>

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update OrderEventEntity e set e.status = 'SENDING', e.leaseToken = :token, e.leaseUntil = :until where e.id in :ids")
    fun lease(ids: List<Long>, token: String, until: Instant): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @NativeQuery("DELETE FROM order_events WHERE status = 'PUBLISHED' AND created_at < :before LIMIT 1000")
    fun purgePublished(before: Instant): Int
}
