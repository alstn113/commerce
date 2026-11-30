package com.daon.commerce.order.ordering.infra.persistence.repository

import com.daon.commerce.order.ordering.infra.persistence.entity.OrderUnitEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface OrderUnitJpaRepository : JpaRepository<OrderUnitEntity, Long> {
    fun findAllByOrderIdOrderById(orderId: Long): List<OrderUnitEntity>

    fun findAllByOrderIdAndCanceledAtIsNullOrderById(orderId: Long): List<OrderUnitEntity>

    @Query(
        """
        select coalesce(sum(orderUnit.paidAmount), 0) from OrderUnitEntity orderUnit
        where orderUnit.orderId = :orderId and orderUnit.canceledAt is null
        """,
    )
    fun sumActivePaid(orderId: Long): Long

    @Modifying
    @Query(
        """
        update OrderUnitEntity orderUnit
        set orderUnit.discountAmount = 0, orderUnit.paidAmount = orderUnit.unitPrice
        where orderUnit.orderId = :orderId
        """,
    )
    fun resetDiscounts(orderId: Long): Int

    @Modifying
    @Query(
        """
        update OrderUnitEntity orderUnit
        set orderUnit.discountAmount = :discount, orderUnit.paidAmount = orderUnit.unitPrice - :discount
        where orderUnit.id = :id
        """,
    )
    fun applyDiscount(id: Long, discount: Long): Int

    @Modifying
    @Query(
        """
        update OrderUnitEntity orderUnit
        set orderUnit.canceledAt = :now
        where orderUnit.orderId = :orderId and orderUnit.id in :ids and orderUnit.canceledAt is null
        """,
    )
    fun cancel(orderId: Long, ids: List<Long>, now: Instant): Int
}
