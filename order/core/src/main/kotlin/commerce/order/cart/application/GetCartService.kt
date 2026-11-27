package commerce.order.cart.application

import commerce.order.cart.application.dto.CartLine
import commerce.order.cart.application.dto.CartQuery
import commerce.order.cart.application.port.CartRepository
import org.springframework.stereotype.Service

@Service
class GetCartService(private val cartRepository: CartRepository) {
    operator fun invoke(query: CartQuery): List<CartLine> {
        return cartRepository.lines(query.userId)
    }
}
