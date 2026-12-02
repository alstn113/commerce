package com.commerce.order.product.infra.persistence

import com.commerce.order.product.application.ProductRepository
import com.commerce.order.product.domain.Product
import com.commerce.order.product.domain.ProductSearchCondition
import com.commerce.order.product.domain.ProductStatus
import com.commerce.order.product.infra.persistence.entity.ProductEntity
import com.commerce.order.product.infra.persistence.repository.ProductJpaRepository
import com.commerce.order.product.infra.persistence.repository.ProductQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class ProductPersistenceAdapter(
    private val productJpaRepository: ProductJpaRepository,
    private val productQueryRepository: ProductQueryRepository,
    private val entityManager: EntityManager,
) : ProductRepository {
    override fun create(
        name: String,
        category: String,
        optionNames: List<String>,
        price: Long,
        now: Instant,
    ): Product {
        val product = ProductEntity(
            name = name,
            representativeAmount = price,
            firstOptionName = optionNames.getOrNull(0),
            secondOptionName = optionNames.getOrNull(1),
            category = category,
            status = ProductStatus.ON_SALE,
            version = INITIAL_VERSION,
            updatedAt = now,
        )
        entityManager.persist(product)
        entityManager.flush()
        return product.toDomain()
    }

    override fun lock(productId: Long): Product? {
        productJpaRepository.lockById(productId) ?: return null
        return productQueryRepository.find(productId)
    }

    override fun update(product: Product, now: Instant): Product {
        productQueryRepository.update(
            changed = product,
            now = now,
        )
        return checkNotNull(productQueryRepository.find(product.id)) { "product ${product.id} vanished" }
    }

    @Transactional(readOnly = true)
    override fun find(productId: Long): Product? {
        return productQueryRepository.find(productId)
    }

    @Transactional(readOnly = true)
    override fun findAll(productIds: Collection<Long>): List<Product> {
        if (productIds.isEmpty()) {
            return emptyList()
        }
        return productQueryRepository.findAll(productIds)
    }

    @Transactional(readOnly = true)
    override fun findOnSale(category: String?, before: Long?, limit: Int): List<Product> {
        return productQueryRepository.findOnSale(
            category = category,
            before = before,
            limit = limit,
        )
    }

    @Transactional(readOnly = true)
    override fun findForAdministration(status: ProductStatus?, before: Long?, limit: Int): List<Product> {
        return productQueryRepository.findForAdministration(
            status = status,
            before = before,
            limit = limit,
        )
    }

    @Transactional(readOnly = true)
    override fun scan(afterId: Long, limit: Int): List<Product> {
        return productQueryRepository.scan(
            afterId = afterId,
            limit = limit,
        )
    }

    @Transactional(readOnly = true)
    override fun searchOnSale(condition: ProductSearchCondition): List<Product> {
        return productQueryRepository.searchByFulltext(condition)
    }

    companion object {
        private const val INITIAL_VERSION = 1L
    }
}
