package commerce.order.cart.application

import commerce.order.cart.application.port.CartRepository
import org.springframework.stereotype.Service

@Service
class GetCartService(private val cart: CartRepository) {
    operator fun invoke(userId: Long) = cart.lines(userId)
}
