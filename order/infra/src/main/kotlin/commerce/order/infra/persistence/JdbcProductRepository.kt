package commerce.order.infra.persistence

import commerce.order.application.ProductRepository
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

@Repository
class JdbcProductRepository(private val db: JdbcClient) : ProductRepository {
    override fun create(name: String, price: Long, stock: Int): Long {
        db.sql("INSERT INTO products(name, price, stock) VALUES (?, ?, ?)").params(name, price, stock).update()
        return db.lastId()
    }

    override fun changePrice(productId: Long, price: Long) {
        db.sql("UPDATE products SET price = ? WHERE id = ?").params(price, productId).update()
    }

    override fun tryDecreaseStock(productId: Long, quantity: Int) =
        db.sql("UPDATE products SET stock = stock - ? WHERE id = ? AND stock >= ?").params(quantity, productId, quantity).update() == 1

    override fun lockAll(productIds: Collection<Long>) {
        if (productIds.isEmpty()) return
        db.sql("SELECT id FROM products WHERE id IN (:ids) ORDER BY id FOR UPDATE").param("ids", productIds).query(Long::class.java).list()
    }

    override fun increaseStock(productId: Long, quantity: Int) {
        db.sql("UPDATE products SET stock = stock + ? WHERE id = ?").params(quantity, productId).update()
    }
}
