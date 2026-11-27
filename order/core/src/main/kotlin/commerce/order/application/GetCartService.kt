package commerce.order.application

import commerce.order.application.port.CartRepository
import org.springframework.stereotype.Service

@Service
class GetCartService(private val cart: CartRepository) {
    operator fun invoke(userId: Long) = cart.lines(userId)
}
