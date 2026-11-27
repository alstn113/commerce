package commerce.order.order.infra.persistence.repository

import commerce.order.order.infra.persistence.entity.OrderUnitEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface OrderUnitJpaRepository : JpaRepository<OrderUnitEntity, Long> {
    fun findAllByOrderIdOrderById(orderId: Long): List<OrderUnitEntity>

    fun findAllByOrderIdAndCanceledAtIsNullOrderById(orderId: Long): List<OrderUnitEntity>

    @Query("select coalesce(sum(u.paid), 0) from OrderUnitEntity u where u.orderId = :orderId and u.canceledAt is null")
    fun sumActivePaid(orderId: Long): Long

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update OrderUnitEntity u set u.discount = 0, u.paid = u.unitPrice where u.orderId = :orderId")
    fun resetDiscounts(orderId: Long): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update OrderUnitEntity u set u.discount = :discount, u.paid = u.unitPrice - :discount where u.id = :id")
    fun applyDiscount(id: Long, discount: Long): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update OrderUnitEntity u set u.canceledAt = :now where u.id in :ids")
    fun cancel(ids: List<Long>, now: Instant): Int
}
