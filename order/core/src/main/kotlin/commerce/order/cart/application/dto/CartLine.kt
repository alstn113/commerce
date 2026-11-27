package commerce.order.cart.application.dto

data class CartLine(
    val productId: Long,
    val name: String,
    val price: Long,
    val quantity: Int,
)
