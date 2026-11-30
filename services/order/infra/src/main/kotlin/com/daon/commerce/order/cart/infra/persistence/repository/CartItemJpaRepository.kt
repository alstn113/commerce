package com.daon.commerce.order.cart.infra.persistence.repository

import com.daon.commerce.order.cart.infra.persistence.entity.CartItemEntity
import com.daon.commerce.order.cart.infra.persistence.entity.CartItemId
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query

interface CartItemJpaRepository : JpaRepository<CartItemEntity, CartItemId> {
    @Modifying
    @NativeQuery(
        """
        INSERT INTO carts(user_id) VALUES (:userId)
        ON DUPLICATE KEY UPDATE user_id = user_id
        """,
    )
    fun lockOwner(userId: Long): Int

    @Modifying
    @NativeQuery(
        """
        INSERT INTO cart_items(user_id, sku_id, quantity)
        VALUES (:userId, :skuId, :quantity)
        ON DUPLICATE KEY UPDATE quantity = quantity + VALUES(quantity)
        """,
    )
    fun addQuantity(userId: Long, skuId: Long, quantity: Int): Int

    @Modifying
    @Query(
        """
        update CartItemEntity item
        set item.quantity = :quantity
        where item.userId = :userId and item.skuId = :skuId
        """,
    )
    fun updateQuantity(userId: Long, skuId: Long, quantity: Int): Int

    @Modifying
    @NativeQuery(
        """
        UPDATE cart_items SET quantity = GREATEST(quantity - :quantity, 0)
        WHERE user_id = :userId AND sku_id = :skuId
        """,
    )
    fun subtractQuantity(userId: Long, skuId: Long, quantity: Int): Int

    @Modifying
    @Query(
        """
        delete from CartItemEntity item
        where item.userId = :userId and item.skuId = :skuId
        """,
    )
    fun deleteLine(userId: Long, skuId: Long): Int

    @Modifying
    @Query(
        """
        delete from CartItemEntity item
        where item.userId = :userId and item.skuId = :skuId and item.quantity <= 0
        """,
    )
    fun deleteEmpty(userId: Long, skuId: Long): Int

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        """
        select item from CartItemEntity item
        where item.userId = :userId
        order by item.skuId
        """,
    )
    fun findAllForUpdate(userId: Long): List<CartItemEntity>
}
