package commerce.order.application

import commerce.order.application.port.CartRepository
import org.springframework.stereotype.Service

@Service
class ChangeCartItemQuantityService(private val cart: CartRepository) {
    operator fun invoke(userId: Long, productId: Long, quantity: Int) =
        if (quantity <= 0) cart.remove(userId, productId) else cart.setQuantity(userId, productId, quantity)
}
