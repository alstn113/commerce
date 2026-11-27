package commerce.order.product.infra.persistence

import commerce.order.product.application.port.ProductRepository
import commerce.order.product.infra.persistence.entity.ProductEntity
import commerce.order.product.infra.persistence.repository.ProductJpaRepository
import commerce.order.product.infra.persistence.repository.ProductQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
@Transactional
class ProductPersistenceAdapter(
    private val products: ProductJpaRepository,
    private val queries: ProductQueryRepository,
    private val entityManager: EntityManager,
) : ProductRepository {
    override fun create(name: String, price: Long, stock: Int): Long {
        val product = ProductEntity(name = name, price = price, stock = stock)
        entityManager.persist(product)
        entityManager.flush()
        return checkNotNull(product.id) { "product id not generated" }
    }

    override fun changePrice(productId: Long, price: Long) {
        products.updatePrice(productId, price)
    }

    override fun tryDecreaseStock(productId: Long, quantity: Int) = queries.decreaseStockIfEnough(productId, quantity)

    override fun stockOf(productIds: Collection<Long>): Map<Long, Int> = if (productIds.isEmpty()) emptyMap() else queries.stockOf(productIds)

    override fun lockAll(productIds: Collection<Long>) {
        if (productIds.isEmpty()) return
        products.findAllForUpdate(productIds)
    }

    override fun increaseStock(productId: Long, quantity: Int) {
        products.increaseStock(productId, quantity)
    }
}
