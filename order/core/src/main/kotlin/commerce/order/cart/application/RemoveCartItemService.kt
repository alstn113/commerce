package commerce.order.cart.application

import commerce.order.cart.application.dto.RemoveCartItemCommand
import commerce.order.cart.application.port.CartRepository
import org.springframework.stereotype.Service

@Service
class RemoveCartItemService(private val cartRepository: CartRepository) {
    operator fun invoke(command: RemoveCartItemCommand) {
        cartRepository.remove(
            userId = command.userId,
            productId = command.productId,
        )
    }
}
