package com.commerce.order.ordering.infra.persistence.repository

import com.commerce.order.ordering.infra.persistence.entity.OrderItemUnitEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface OrderItemUnitJpaRepository : JpaRepository<OrderItemUnitEntity, Long> {
    fun findAllByOrderIdOrderById(orderId: Long): List<OrderItemUnitEntity>

    fun findAllByOrderIdAndCanceledAtIsNullOrderById(orderId: Long): List<OrderItemUnitEntity>

    @Query(
        """
        select coalesce(sum(itemUnit.amountAfterDiscount), 0) from OrderItemUnitEntity itemUnit
        where itemUnit.orderId = :orderId and itemUnit.canceledAt is null
        """,
    )
    fun sumActivePaid(orderId: Long): Long

    @Modifying
    @Query(
        """
        update OrderItemUnitEntity itemUnit
        set itemUnit.discountAmount = 0, itemUnit.amountAfterDiscount = itemUnit.unitPrice
        where itemUnit.orderId = :orderId
        """,
    )
    fun resetDiscounts(orderId: Long): Int

    @Modifying
    @Query(
        """
        update OrderItemUnitEntity itemUnit
        set itemUnit.discountAmount = :discount, itemUnit.amountAfterDiscount = itemUnit.unitPrice - :discount
        where itemUnit.id = :id
        """,
    )
    fun applyDiscount(id: Long, discount: Long): Int

    @Modifying
    @Query(
        """
        update OrderItemUnitEntity itemUnit
        set itemUnit.canceledAt = :now
        where itemUnit.orderId = :orderId and itemUnit.id in :ids and itemUnit.canceledAt is null
        """,
    )
    fun cancel(orderId: Long, ids: List<Long>, now: Instant): Int
}
