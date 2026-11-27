package commerce.order.product.presentation.api

import commerce.order.product.application.CreateProductService
import commerce.order.product.presentation.api.dto.CreateProductRequest
import commerce.order.product.presentation.api.dto.CreatedProductResponse
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class ProductController(
    private val createProduct: CreateProductService,
) {
    @PostMapping("/products")
    fun createProduct(@RequestBody r: CreateProductRequest) = CreatedProductResponse(createProduct(r.name, r.price, r.stock))
}
