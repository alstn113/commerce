package commerce.order.cart.application

import commerce.order.cart.application.port.CartRepository
import org.springframework.stereotype.Service

@Service
class AddCartItemService(private val cart: CartRepository) {
    operator fun invoke(userId: Long, productId: Long, quantity: Int) {
        require(quantity > 0)
        cart.add(userId, productId, quantity) // 담기 = 더하기
    }
}
