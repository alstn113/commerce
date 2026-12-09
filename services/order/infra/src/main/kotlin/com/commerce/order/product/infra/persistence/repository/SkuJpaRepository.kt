package com.commerce.order.product.infra.persistence.repository

import com.commerce.order.product.infra.persistence.entity.SkuEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query

interface SkuJpaRepository : JpaRepository<SkuEntity, Long> {
    fun existsByProductIdAndFirstOptionValueAndSecondOptionValue(
        productId: Long,
        firstOptionValue: String,
        secondOptionValue: String,
    ): Boolean

    @NativeQuery(
        """
        SELECT id FROM skus FORCE INDEX (PRIMARY)
        WHERE id IN (:ids)
        ORDER BY id
        FOR UPDATE
        """,
    )
    fun lockIds(ids: Collection<Long>): List<Long>

    @Query("select sku.id from SkuEntity sku where sku.productId = :productId order by sku.id")
    fun findIdsByProductId(productId: Long): List<Long>

    @Modifying
    @Query(
        """
        update SkuEntity sku
        set sku.availableQuantity = sku.availableQuantity + :quantity
        where sku.id = :id
        """,
    )
    fun increaseStock(id: Long, quantity: Int): Int
}
