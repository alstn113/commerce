package commerce.order.cart.infra.persistence

import commerce.order.cart.application.dto.CartLine
import commerce.order.cart.application.port.CartRepository
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

@Repository
class JdbcCartRepository(private val db: JdbcClient) : CartRepository {
    override fun add(userId: Long, productId: Long, quantity: Int) {
        db.sql(
            """INSERT INTO cart_items(user_id, product_id, quantity) VALUES (?, ?, ?)
               ON DUPLICATE KEY UPDATE quantity = quantity + VALUES(quantity)""",
        ).params(userId, productId, quantity).update()
    }

    override fun setQuantity(userId: Long, productId: Long, quantity: Int) {
        db.sql("UPDATE cart_items SET quantity = ? WHERE user_id = ? AND product_id = ?").params(quantity, userId, productId).update()
    }

    override fun remove(userId: Long, productId: Long) {
        db.sql("DELETE FROM cart_items WHERE user_id = ? AND product_id = ?").params(userId, productId).update()
    }

    override fun lines(userId: Long): List<CartLine> =
        db.sql(
            """SELECT p.id, p.name, p.price, c.quantity FROM cart_items c JOIN products p ON p.id = c.product_id
               WHERE c.user_id = ? ORDER BY p.id""",
        ).param(userId).query { rs, _ -> CartLine(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getInt(4)) }.list()

    override fun lockLines(userId: Long): List<CartLine> {
        db.sql("SELECT product_id FROM cart_items WHERE user_id = ? ORDER BY product_id FOR UPDATE").param(userId).query(Long::class.java).list()
        return lines(userId)
    }

    override fun clear(userId: Long) {
        db.sql("DELETE FROM cart_items WHERE user_id = ?").param(userId).update()
    }

    override fun removePurchased(userId: Long, quantities: Map<Long, Int>) {
        // 상품 ID 순서로, 산 상품 행만 건드립니다(같은 사용자의 두 결제가 동시에 끝나도 교착하지 않게).
        quantities.toSortedMap().forEach { (productId, q) ->
            db.sql("UPDATE cart_items SET quantity = quantity - ? WHERE user_id = ? AND product_id = ?").params(q, userId, productId).update()
            db.sql("DELETE FROM cart_items WHERE user_id = ? AND product_id = ? AND quantity <= 0").params(userId, productId).update()
        }
    }
}
