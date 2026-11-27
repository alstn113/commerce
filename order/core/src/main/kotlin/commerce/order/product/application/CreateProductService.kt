package commerce.order.product.application

import commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class CreateProductService(private val products: ProductRepository) {
    @Transactional
    operator fun invoke(name: String, price: Long, stock: Int): Long {
        require(price > 0 && stock >= 0)
        return products.create(name, price, stock)
    }
}
