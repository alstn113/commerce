package commerce.order.presentation.api.dto

data class CreateProductRequest(val name: String, val price: Long, val stock: Int)
