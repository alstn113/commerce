package com.daon.commerce.order.cart.infra.persistence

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
    override fun add(
        userId: Long,
        productId: Long,
        quantity: Int,
    ) {
        cartItemJpaRepository.addQuantity(
            userId = userId,
            productId = productId,
            quantity = quantity,
        )
    }

    override fun setQuantity(
        userId: Long,
        productId: Long,
        quantity: Int,
    ) {
        cartItemJpaRepository.updateQuantity(
            userId = userId,
            productId = productId,
            quantity = quantity,
        )
    }

    override fun remove(
        userId: Long,
        productId: Long,
    ) {
        cartItemJpaRepository.deleteLine(
            userId = userId,
            productId = productId,
        )
    }

    override fun lines(userId: Long): List<CartLine> {
        return cartItemQueryRepository.lines(userId)
    }

    override fun lockLines(userId: Long): List<CartLine> {
        cartItemJpaRepository.findAllForUpdate(userId)
        return lines(userId)
    }

    override fun clear(userId: Long) {
        cartItemJpaRepository.deleteAllOfUser(userId)
    }

    override fun removePurchased(
        userId: Long,
        quantities: Map<Long, Int>,
    ) {
        quantities.toSortedMap().forEach { (productId, quantity) ->
            cartItemJpaRepository.subtractQuantity(
                userId = userId,
                productId = productId,
                quantity = quantity,
            )
            cartItemJpaRepository.deleteEmpty(
                userId = userId,
                productId = productId,
            )
        }
    }
}
