package com.daon.commerce.order.cart.infra.persistence

import com.daon.commerce.order.cart.application.dto.CartEntry
import com.daon.commerce.order.cart.application.dto.CartLine
import com.daon.commerce.order.cart.application.port.CartRepository
import com.daon.commerce.order.cart.infra.persistence.repository.CartItemJpaRepository
import com.daon.commerce.order.cart.infra.persistence.repository.CartItemQueryRepository
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
@Transactional
class CartPersistenceAdapter(
    private val cartItemJpaRepository: CartItemJpaRepository,
    private val cartItemQueryRepository: CartItemQueryRepository,
) : CartRepository {
    override fun lockOwner(userId: Long) {
        cartItemJpaRepository.lockOwner(userId)
    }

    override fun add(userId: Long, skuId: Long, quantity: Int) {
        cartItemJpaRepository.addQuantity(
            userId = userId,
            skuId = skuId,
            quantity = quantity,
        )
    }

    override fun setQuantity(userId: Long, skuId: Long, quantity: Int) {
        cartItemJpaRepository.updateQuantity(
            userId = userId,
            skuId = skuId,
            quantity = quantity,
        )
    }

    override fun remove(userId: Long, skuId: Long) {
        cartItemJpaRepository.deleteLine(
            userId = userId,
            skuId = skuId,
        )
    }

    @Transactional(readOnly = true)
    override fun lines(userId: Long): List<CartLine> {
        return cartItemQueryRepository.lines(userId)
    }

    @Transactional(readOnly = true)
    override fun entries(userId: Long): List<CartEntry> {
        return cartItemQueryRepository.entries(userId)
    }

    override fun lockEntries(userId: Long): List<CartEntry> {
        return cartItemJpaRepository
            .findAllForUpdate(userId)
            .map { item -> CartEntry(skuId = item.skuId, quantity = item.quantity) }
    }

    override fun removePurchased(userId: Long, quantities: Map<Long, Int>) {
        quantities.toSortedMap().forEach { (skuId, quantity) ->
            cartItemJpaRepository.subtractQuantity(
                userId = userId,
                skuId = skuId,
                quantity = quantity,
            )
            cartItemJpaRepository.deleteEmpty(
                userId = userId,
                skuId = skuId,
            )
        }
    }
}
