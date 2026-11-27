package commerce.order.product.infra.persistence.repository

import commerce.order.product.infra.persistence.entity.ProductEntity
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface ProductJpaRepository : JpaRepository<ProductEntity, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        """
        select product from ProductEntity product
        where product.id in :ids
        order by product.id
        """,
    )
    fun findAllForUpdate(ids: Collection<Long>): List<ProductEntity>

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update ProductEntity product
        set product.price = :price
        where product.id = :id
        """,
    )
    fun updatePrice(
        id: Long,
        price: Long,
    ): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
        """
        update ProductEntity product
        set product.stock = product.stock + :quantity
        where product.id = :id
        """,
    )
    fun increaseStock(
        id: Long,
        quantity: Int,
    ): Int
}
