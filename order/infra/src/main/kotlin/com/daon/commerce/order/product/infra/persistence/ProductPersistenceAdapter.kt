package com.daon.commerce.order.product.infra.persistence

import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.infra.persistence.entity.ProductEntity
import com.daon.commerce.order.product.infra.persistence.repository.ProductJpaRepository
import com.daon.commerce.order.product.infra.persistence.repository.ProductQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
@Transactional
class ProductPersistenceAdapter(
    private val productJpaRepository: ProductJpaRepository,
    private val productQueryRepository: ProductQueryRepository,
    private val entityManager: EntityManager,
) : ProductRepository {
    override fun create(
        name: String,
        price: Long,
        stock: Int,
    ): Long {
        val product = ProductEntity(
            name = name,
            price = price,
            stock = stock,
        )
        entityManager.persist(product)
        entityManager.flush()
        return checkNotNull(product.id) { "product id not generated" }
    }

    override fun changePrice(
        productId: Long,
        price: Long,
    ) {
        productJpaRepository.updatePrice(
            id = productId,
            price = price,
        )
    }

    override fun decreaseStock(
        productId: Long,
        quantity: Int,
    ): Boolean {
        return productQueryRepository.decreaseStock(
            productId = productId,
            quantity = quantity,
        )
    }

    override fun stockOf(productIds: Collection<Long>): Map<Long, Int> {
        if (productIds.isEmpty()) {
            return emptyMap()
        }
        return productQueryRepository.stockOf(productIds)
    }

    override fun lockAll(productIds: Collection<Long>) {
        if (productIds.isEmpty()) {
            return
        }
        productJpaRepository.findAllForUpdate(productIds)
    }

    override fun increaseStock(
        productId: Long,
        quantity: Int,
    ) {
        productJpaRepository.increaseStock(
            id = productId,
            quantity = quantity,
        )
    }
}
