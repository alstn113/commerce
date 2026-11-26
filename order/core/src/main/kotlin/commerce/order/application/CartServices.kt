package commerce.order.application

import org.springframework.stereotype.Service

@Service
class AddCartItemService(private val cart: CartRepository) {
    operator fun invoke(userId: Long, productId: Long, quantity: Int) {
        require(quantity > 0)
        cart.add(userId, productId, quantity) // 담기 = 더하기
    }
}

@Service
class ChangeCartItemQuantityService(private val cart: CartRepository) {
    operator fun invoke(userId: Long, productId: Long, quantity: Int) =
        if (quantity <= 0) cart.remove(userId, productId) else cart.setQuantity(userId, productId, quantity)
}

@Service
class RemoveCartItemService(private val cart: CartRepository) {
    operator fun invoke(userId: Long, productId: Long) = cart.remove(userId, productId)
}

@Service
class GetCartService(private val cart: CartRepository) {
    operator fun invoke(userId: Long) = cart.lines(userId)
}
