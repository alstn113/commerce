package commerce.order.cart.infra.persistence.repository

import commerce.order.cart.infra.persistence.entity.CartItemEntity
import commerce.order.cart.infra.persistence.entity.CartItemId
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.NativeQuery
import org.springframework.data.jpa.repository.Query

interface CartItemJpaRepository : JpaRepository<CartItemEntity, CartItemId> {
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @NativeQuery(
        """
        INSERT INTO cart_items(user_id, product_id, quantity)
        VALUES (:userId, :productId, :quantity)
        ON DUPLICATE KEY UPDATE quantity = quantity + VALUES(quantity)
        """,
    )
    fun addQuantity(
        userId: Long,
        productId: Long,
        quantity: Int,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update CartItemEntity item
        set item.quantity = :quantity
        where item.userId = :userId and item.productId = :productId
        """,
    )
    fun updateQuantity(
        userId: Long,
        productId: Long,
        quantity: Int,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update CartItemEntity item
        set item.quantity = item.quantity - :quantity
        where item.userId = :userId and item.productId = :productId
        """,
    )
    fun subtractQuantity(
        userId: Long,
        productId: Long,
        quantity: Int,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        delete from CartItemEntity item
        where item.userId = :userId and item.productId = :productId
        """,
    )
    fun deleteLine(
        userId: Long,
        productId: Long,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        delete from CartItemEntity item
        where item.userId = :userId and item.productId = :productId and item.quantity <= 0
        """,
    )
    fun deleteIfEmpty(
        userId: Long,
        productId: Long,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        delete from CartItemEntity item
        where item.userId = :userId
        """,
    )
    fun deleteAllOfUser(userId: Long): Int

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        """
        select item from CartItemEntity item
        where item.userId = :userId
        order by item.productId
        """,
    )
    fun findAllForUpdate(userId: Long): List<CartItemEntity>
}
