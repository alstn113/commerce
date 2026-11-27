package commerce.order.order.infra.persistence.repository

import commerce.order.order.infra.persistence.entity.OrderEntity
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface OrderJpaRepository : JpaRepository<OrderEntity, Long> {
    @Query("select placedOrder.userId from OrderEntity placedOrder where placedOrder.id = :id")
    fun findUserId(id: Long): Long?

    @Query("select placedOrder.paidAmount from OrderEntity placedOrder where placedOrder.id = :id")
    fun findPaidAmount(id: Long): Long?

    @Query(
        """
        select placedOrder.id from OrderEntity placedOrder
        where placedOrder.status = 'PENDING' and placedOrder.payDeadline <= :now
        order by placedOrder.id
        """,
    )
    fun findExpiredPendingIds(
        now: Instant,
        limit: Limit,
    ): List<Long>

    @Query(
        value = """
        SELECT id FROM orders FORCE INDEX (ix_user_status)
        WHERE user_id = :userId AND status = 'PENDING'
        ORDER BY id
        FOR UPDATE
        """,
        nativeQuery = true,
    )
    fun lockPendingIds(userId: Long): List<Long>

    @Query("select placedOrder.id from OrderEntity placedOrder where placedOrder.status = 'HOLD'")
    fun findHeldIds(): List<Long>

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update OrderEntity placedOrder
        set placedOrder.status = 'CANCELED',
            placedOrder.cancelCompletedAt = :completedAt,
            placedOrder.cancelFault = :fault
        where placedOrder.id = :id
        """,
    )
    fun markCanceled(
        id: Long,
        completedAt: Instant,
        fault: String?,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update OrderEntity placedOrder
        set placedOrder.couponResult = :result
        where placedOrder.id = :id
        """,
    )
    fun updateCouponResult(
        id: Long,
        result: String?,
    ): Int
}
