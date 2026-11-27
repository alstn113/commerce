package commerce.order.order.infra.persistence.repository

import commerce.order.order.infra.persistence.entity.OrderEntity
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface OrderJpaRepository : JpaRepository<OrderEntity, Long> {
    @Query("select o.userId from OrderEntity o where o.id = :id")
    fun findUserId(id: Long): Long?

    @Query("select o.paidAmount from OrderEntity o where o.id = :id")
    fun findPaidAmount(id: Long): Long?

    @Query("select o.id from OrderEntity o where o.status = 'PENDING' and o.payDeadline <= :now order by o.id")
    fun findExpiredPendingIds(now: Instant, limit: Limit): List<Long>

    @Query("select o.id from OrderEntity o where o.status = 'HOLD'")
    fun findHeldIds(): List<Long>

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update OrderEntity o set o.status = 'CANCELED', o.cancelCompletedAt = :completedAt, o.cancelFault = :fault
        where o.id = :id
        """,
    )
    fun markCanceled(id: Long, completedAt: Instant, fault: String?): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update OrderEntity o set o.couponResult = :result where o.id = :id")
    fun updateCouponResult(id: Long, result: String?): Int
}
