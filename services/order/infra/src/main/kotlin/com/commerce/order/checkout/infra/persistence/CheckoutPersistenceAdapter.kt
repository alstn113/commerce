package com.commerce.order.checkout.infra.persistence

import com.commerce.order.checkout.application.CheckoutRepository
import com.commerce.order.checkout.domain.Checkout
import com.commerce.order.checkout.domain.CheckoutItem
import com.commerce.order.checkout.domain.CheckoutStatus
import com.commerce.order.checkout.infra.persistence.entity.CheckoutEntity
import com.commerce.order.checkout.infra.persistence.entity.CheckoutItemEntity
import com.commerce.order.checkout.infra.persistence.repository.CheckoutItemJpaRepository
import com.commerce.order.checkout.infra.persistence.repository.CheckoutJpaRepository
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class CheckoutPersistenceAdapter(
    private val checkoutJpaRepository: CheckoutJpaRepository,
    private val checkoutItemJpaRepository: CheckoutItemJpaRepository,
) : CheckoutRepository {
    override fun insert(
        userId: Long,
        items: List<CheckoutItem>,
        expiresAt: Instant,
        now: Instant,
    ): Long {
        require(items.isNotEmpty()) { "checkout needs at least one item" }
        val checkout = checkoutJpaRepository.save(
            CheckoutEntity(
                userId = userId,
                status = CheckoutStatus.OPEN,
                totalAmount = items.sumOf { item -> item.lineAmount },
                expiresAt = expiresAt,
                createdAt = now,
            ),
        )
        val checkoutId = checkNotNull(checkout.id) { "checkout id not generated" }
        checkoutItemJpaRepository.saveAll(
            items.map { item ->
                CheckoutItemEntity(
                    checkoutId = checkoutId,
                    skuId = item.skuId,
                    productName = item.productName,
                    optionSummary = item.optionSummary,
                    unitPrice = item.unitPrice,
                    quantity = item.quantity,
                )
            },
        )
        return checkoutId
    }

    @Transactional(readOnly = true)
    override fun find(checkoutId: Long, userId: Long): Checkout? {
        val checkout = checkoutJpaRepository.findOwned(id = checkoutId, userId = userId) ?: return null
        val items = checkoutItemJpaRepository
            .findAllByCheckoutIdOrderBySkuId(checkoutId)
            .map { item -> item.toDomain() }
        return checkout.toDomain(items)
    }

    override fun lock(checkoutId: Long, userId: Long): Checkout? {
        val checkout = checkoutJpaRepository.findOwnedForUpdate(id = checkoutId, userId = userId) ?: return null
        val items = checkoutItemJpaRepository
            .findAllByCheckoutIdOrderBySkuId(checkoutId)
            .map { item -> item.toDomain() }
        return checkout.toDomain(items)
    }

    override fun markOrdered(checkoutId: Long, orderId: Long): Boolean {
        return checkoutJpaRepository.markOrdered(id = checkoutId, orderId = orderId) == 1
    }

    override fun selectCoupon(
        checkoutId: Long,
        userId: Long,
        userCouponId: Long?,
        discountAmount: Long,
        now: Instant,
    ): Boolean {
        return checkoutJpaRepository.selectCoupon(
            id = checkoutId,
            userId = userId,
            userCouponId = userCouponId,
            discountAmount = discountAmount,
            now = now,
        ) == 1
    }

    override fun purgeExpired(before: Instant, limit: Int): Int {
        val ids = checkoutJpaRepository.findExpiredIds(before = before, limit = Limit.of(limit))
        if (ids.isEmpty()) {
            return 0
        }
        checkoutItemJpaRepository.deleteByCheckoutIds(ids)
        return checkoutJpaRepository.deleteByIds(ids)
    }
}
