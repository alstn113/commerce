package com.commerce.order.ordering.infra.persistence.repository

import com.commerce.order.common.domain.CancelFault
import com.commerce.order.ordering.infra.persistence.entity.OrderEntity
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface OrderJpaRepository : JpaRepository<OrderEntity, Long> {
    @Query("select placedOrder.userId from OrderEntity placedOrder where placedOrder.id = :id")
    fun findUserId(id: Long): Long?

    @Query(
        """
        select placedOrder.id from OrderEntity placedOrder
        where placedOrder.status = com.commerce.order.ordering.domain.OrderStatus.PENDING
          and placedOrder.paymentStartDeadline <= :now
        order by placedOrder.id
        """,
    )
    fun findExpiredPendingIds(now: Instant, limit: Limit): List<Long>

    @Query(
        """
        select placedOrder.id from OrderEntity placedOrder
        where placedOrder.status = com.commerce.order.ordering.domain.OrderStatus.PAYING
          and (placedOrder.reservationDeadline <= :now
               or (placedOrder.reservationDeadline is null and placedOrder.createdAt <= :legacyCreatedBefore))
        order by placedOrder.reservationDeadline, placedOrder.id
        """,
    )
    fun findExpiredPayingIds(now: Instant, legacyCreatedBefore: Instant, limit: Limit): List<Long>

    @Query(
        value = """
        SELECT id FROM orders FORCE INDEX (idx_orders_user_id_status)
        WHERE user_id = :userId AND status = 'PENDING'
        ORDER BY id
        """,
        nativeQuery = true,
    )
    fun findPendingIds(userId: Long): List<Long>

    @Query(
        value = """
        SELECT id FROM orders FORCE INDEX (PRIMARY)
        WHERE id IN (:ids) AND user_id = :userId AND status = 'PENDING'
        ORDER BY id
        FOR UPDATE
        """,
        nativeQuery = true,
    )
    fun lockPendingIdsByPrimaryKey(ids: Collection<Long>, userId: Long): List<Long>

    @Query(
        """
        select placedOrder.id from OrderEntity placedOrder
        where placedOrder.status = com.commerce.order.ordering.domain.OrderStatus.HOLD
        """,
    )
    fun findHeldIds(): List<Long>

    @Modifying
    @Query(
        """
        update OrderEntity placedOrder
        set placedOrder.status = com.commerce.order.ordering.domain.OrderStatus.CANCELED,
            placedOrder.cancelCompletedAt = :completedAt,
            placedOrder.cancelFault = :fault
        where placedOrder.id = :id
        """,
    )
    fun markCanceled(id: Long, completedAt: Instant, fault: CancelFault?): Int

    @Modifying
    @Query(
        """
        update OrderEntity placedOrder
        set placedOrder.couponResult = :result
        where placedOrder.id = :id
        """,
    )
    fun updateCouponResult(id: Long, result: String?): Int
}
