package commerce.order.product.presentation.api.dto

data class CreateProductRequest(val name: String, val price: Long, val stock: Int)
