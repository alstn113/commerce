package commerce.order.cart.application

import commerce.order.cart.application.dto.AddCartItemCommand
import commerce.order.cart.application.port.CartRepository
import org.springframework.stereotype.Service

@Service
class AddCartItemService(private val cartRepository: CartRepository) {
    operator fun invoke(command: AddCartItemCommand) {
        require(command.quantity > 0)
        cartRepository.add(
            userId = command.userId,
            productId = command.productId,
            quantity = command.quantity,
        )
    }
}
