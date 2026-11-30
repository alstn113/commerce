package com.commerce.order.checkout.infra.persistence.repository

import com.commerce.order.checkout.infra.persistence.entity.CheckoutItemEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface CheckoutItemJpaRepository : JpaRepository<CheckoutItemEntity, Long> {
    fun findAllByCheckoutIdOrderBySkuId(checkoutId: Long): List<CheckoutItemEntity>

    @Modifying
    @Query("delete from CheckoutItemEntity item where item.checkoutId in :checkoutIds")
    fun deleteByCheckoutIds(checkoutIds: Collection<Long>): Int
}
