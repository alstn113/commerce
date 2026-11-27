package commerce.order.cart.presentation.api.dto

import commerce.order.cart.application.dto.AddCartItemCommand

data class AddCartItemRequest(val quantity: Int) {
    fun toCommand(
        userId: Long,
        productId: Long,
    ): AddCartItemCommand {
        return AddCartItemCommand(
            userId = userId,
            productId = productId,
            quantity = quantity,
        )
    }
}
