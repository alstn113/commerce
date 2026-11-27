package commerce.order.application

import commerce.order.application.port.CartRepository
import org.springframework.stereotype.Service

@Service
class RemoveCartItemService(private val cart: CartRepository) {
    operator fun invoke(userId: Long, productId: Long) = cart.remove(userId, productId)
}
