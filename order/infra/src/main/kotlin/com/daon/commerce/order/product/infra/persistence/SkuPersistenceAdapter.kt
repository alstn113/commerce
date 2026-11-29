package com.daon.commerce.order.product.infra.persistence

import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.infra.persistence.entity.SkuEntity
import com.daon.commerce.order.product.infra.persistence.repository.SkuJpaRepository
import com.daon.commerce.order.product.infra.persistence.repository.SkuQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
import java.time.Instant

@Repository
@Transactional
class SkuPersistenceAdapter(
    private val skuJpaRepository: SkuJpaRepository,
    private val skuQueryRepository: SkuQueryRepository,
    private val entityManager: EntityManager,
) : SkuRepository {
    override fun create(sku: Sku, now: Instant): Sku {
        val entity = SkuEntity(
            productId = sku.productId,
            firstOptionValue = sku.firstOptionValue,
            secondOptionValue = sku.secondOptionValue,
            priceAmount = sku.price,
            stock = sku.stock,
            status = sku.status,
            productStatus = sku.productStatus,
            updatedAt = now,
        )
        entityManager.persist(entity)
        entityManager.flush()
        return entity.toDomain()
    }

    @Transactional(readOnly = true)
    override fun hasOption(productId: Long, firstOptionValue: String, secondOptionValue: String): Boolean {
        return skuJpaRepository.existsByProductIdAndFirstOptionValueAndSecondOptionValue(
            productId = productId,
            firstOptionValue = firstOptionValue,
            secondOptionValue = secondOptionValue,
        )
    }

    @Transactional(readOnly = true)
    override fun findByProduct(productId: Long): List<Sku> {
        return skuQueryRepository.findByProduct(productId)
    }

    @Transactional(readOnly = true)
    override fun findAll(skuIds: Collection<Long>): List<Sku> {
        if (skuIds.isEmpty()) {
            return emptyList()
        }
        return skuQueryRepository.findAll(skuIds)
    }

    override fun lockByProduct(productId: Long): List<Sku> {
        return lockAll(skuJpaRepository.findIdsByProductId(productId))
    }

    override fun lockAll(skuIds: Collection<Long>): List<Sku> {
        if (skuIds.isEmpty()) {
            return emptyList()
        }
        // 왜: 엔티티가 아니라 잠근 뒤 읽은 값을 돌려줘야 같은 트랜잭션의 벌크 갱신이 낡은 영속 컨텍스트에 가려지지 않습니다
        skuJpaRepository.lockIds(skuIds.toSortedSet())
        return skuQueryRepository.findAll(skuIds)
    }

    override fun update(sku: Sku, now: Instant) {
        skuQueryRepository.update(
            changed = sku,
            now = now,
        )
    }

    override fun decreaseStock(skuId: Long, quantity: Int): Boolean {
        return skuQueryRepository.decreaseStock(
            skuId = skuId,
            quantity = quantity,
        )
    }

    override fun increaseStock(skuId: Long, quantity: Int) {
        val increased = skuJpaRepository.increaseStock(
            id = skuId,
            quantity = quantity,
        )
        check(increased == 1) { "sku $skuId stock not restored" }
    }

    @Transactional(readOnly = true)
    override fun availableStockOf(productIds: Collection<Long>, queryTimeout: Duration): Map<Long, Int> {
        if (productIds.isEmpty()) {
            return emptyMap()
        }
        return skuQueryRepository.availableStockOf(
            productIds = productIds,
            queryTimeout = queryTimeout,
        )
    }
}
