package commerce.order.order.infra.persistence.repository

import commerce.order.order.infra.persistence.entity.OrderUnitEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface OrderUnitJpaRepository : JpaRepository<OrderUnitEntity, Long> {
    fun findAllByOrderIdOrderById(orderId: Long): List<OrderUnitEntity>

    fun findAllByOrderIdAndCanceledAtIsNullOrderById(orderId: Long): List<OrderUnitEntity>

    @Query(
        """
        select coalesce(sum(orderUnit.paid), 0) from OrderUnitEntity orderUnit
        where orderUnit.orderId = :orderId and orderUnit.canceledAt is null
        """,
    )
    fun sumActivePaid(orderId: Long): Long

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update OrderUnitEntity orderUnit
        set orderUnit.discount = 0, orderUnit.paid = orderUnit.unitPrice
        where orderUnit.orderId = :orderId
        """,
    )
    fun resetDiscounts(orderId: Long): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update OrderUnitEntity orderUnit
        set orderUnit.discount = :discount, orderUnit.paid = orderUnit.unitPrice - :discount
        where orderUnit.id = :id
        """,
    )
    fun applyDiscount(
        id: Long,
        discount: Long,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update OrderUnitEntity orderUnit
        set orderUnit.canceledAt = :now
        where orderUnit.id in :ids
        """,
    )
    fun cancel(
        ids: List<Long>,
        now: Instant,
    ): Int
}
