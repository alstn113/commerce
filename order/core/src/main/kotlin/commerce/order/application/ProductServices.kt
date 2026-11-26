package commerce.order.application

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

@Service
class ChangeProductPriceService(private val products: ProductRepository) {
    operator fun invoke(productId: Long, price: Long) = products.changePrice(productId, price)
}
