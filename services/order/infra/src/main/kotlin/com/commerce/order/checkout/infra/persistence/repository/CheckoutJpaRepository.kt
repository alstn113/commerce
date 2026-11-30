package com.commerce.order.checkout.infra.persistence.repository

import com.commerce.order.checkout.infra.persistence.entity.CheckoutEntity
import jakarta.persistence.LockModeType
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface CheckoutJpaRepository : JpaRepository<CheckoutEntity, Long> {
    @Query("select checkout from CheckoutEntity checkout where checkout.id = :id and checkout.userId = :userId")
    fun findOwned(id: Long, userId: Long): CheckoutEntity?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select checkout from CheckoutEntity checkout where checkout.id = :id and checkout.userId = :userId")
    fun findOwnedForUpdate(id: Long, userId: Long): CheckoutEntity?

    @Modifying
    @Query(
        """
        update CheckoutEntity checkout
        set checkout.status = com.commerce.order.checkout.domain.CheckoutStatus.ORDERED, checkout.orderId = :orderId
        where checkout.id = :id and checkout.status = com.commerce.order.checkout.domain.CheckoutStatus.OPEN
        """,
    )
    fun markOrdered(id: Long, orderId: Long): Int

    @Modifying
    @Query(
        """
        update CheckoutEntity checkout
        set checkout.userCouponId = :userCouponId, checkout.discountAmount = :discountAmount
        where checkout.id = :id and checkout.userId = :userId
          and checkout.status = com.commerce.order.checkout.domain.CheckoutStatus.OPEN
          and checkout.expiresAt > :now
        """,
    )
    fun selectCoupon(
        id: Long,
        userId: Long,
        userCouponId: Long?,
        discountAmount: Long,
        now: Instant,
    ): Int

    @Query("select checkout.id from CheckoutEntity checkout where checkout.expiresAt < :before order by checkout.id")
    fun findExpiredIds(before: Instant, limit: Limit): List<Long>

    @Modifying
    @Query("delete from CheckoutEntity checkout where checkout.id in :ids")
    fun deleteByIds(ids: Collection<Long>): Int
}
