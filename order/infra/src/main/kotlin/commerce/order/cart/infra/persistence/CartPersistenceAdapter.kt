package commerce.order.cart.infra.persistence

import commerce.order.cart.application.dto.CartLine
import commerce.order.cart.application.port.CartRepository
import commerce.order.cart.infra.persistence.repository.CartItemJpaRepository
import commerce.order.cart.infra.persistence.repository.CartItemQueryRepository
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
@Transactional
class CartPersistenceAdapter(
    private val items: CartItemJpaRepository,
    private val queries: CartItemQueryRepository,
) : CartRepository {
    override fun add(userId: Long, productId: Long, quantity: Int) {
        items.addQuantity(userId, productId, quantity)
    }

    override fun setQuantity(userId: Long, productId: Long, quantity: Int) {
        items.updateQuantity(userId, productId, quantity)
    }

    override fun remove(userId: Long, productId: Long) {
        items.deleteLine(userId, productId)
    }

    override fun lines(userId: Long): List<CartLine> = queries.lines(userId)

    override fun lockLines(userId: Long): List<CartLine> {
        items.findAllForUpdate(userId)
        return lines(userId)
    }

    override fun clear(userId: Long) {
        items.deleteAllOfUser(userId)
    }

    override fun removePurchased(userId: Long, quantities: Map<Long, Int>) {
        // 상품 ID 순서로, 산 상품 행만 건드립니다(같은 사용자의 두 결제가 동시에 끝나도 교착하지 않게).
        quantities.toSortedMap().forEach { (productId, quantity) ->
            items.subtractQuantity(userId, productId, quantity)
            items.deleteIfEmpty(userId, productId)
        }
    }
}
