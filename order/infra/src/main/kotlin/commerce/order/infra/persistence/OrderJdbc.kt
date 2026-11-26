package commerce.order.infra.persistence

import commerce.order.application.CartLine
import commerce.order.application.CartRepository
import commerce.order.application.HeldOrder
import commerce.order.application.LockedOrder
import commerce.order.application.OrderRepository
import commerce.order.application.OrderUnit
import commerce.order.application.PaidOrder
import commerce.order.application.ProductRepository
import commerce.order.domain.CancelFault
import commerce.order.domain.OrderStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

internal fun Instant.ts(): Timestamp = Timestamp.from(this)
internal fun JdbcClient.lastId() = sql("SELECT LAST_INSERT_ID()").query(Long::class.java).single()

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

    override fun increaseStock(productId: Long, quantity: Int) {
        db.sql("UPDATE products SET stock = stock + ? WHERE id = ?").params(quantity, productId).update()
    }
}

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

@Repository
class JdbcOrderRepository(private val db: JdbcClient) : OrderRepository {
    override fun insert(userId: Long, total: Long, payDeadline: Instant, lines: List<CartLine>, now: Instant): Long {
        db.sql("INSERT INTO orders(user_id, status, total_amount, paid_amount, pay_deadline, created_at) VALUES (?, 'PENDING', ?, ?, ?, ?)")
            .params(userId, total, total, payDeadline.ts(), now.ts()).update()
        val orderId = db.lastId()
        lines.forEach { l ->
            db.sql("INSERT INTO order_items(order_id, product_id, unit_price, quantity) VALUES (?, ?, ?, ?)")
                .params(orderId, l.productId, l.price, l.quantity).update()
            val itemId = db.lastId()
            // 수량 하나 = 한 행. 부분 취소는 이 행에 저장된 실결제액만 환불합니다.
            repeat(l.quantity) {
                db.sql("INSERT INTO order_units(order_id, item_id, product_id, unit_price, paid) VALUES (?, ?, ?, ?, ?)")
                    .params(orderId, itemId, l.productId, l.price, l.price).update()
            }
        }
        return orderId
    }

    override fun lock(orderId: Long, userId: Long?): LockedOrder? =
        db.sql("SELECT id, user_id, status, total_amount, pay_deadline FROM orders WHERE id = ? AND (? IS NULL OR user_id = ?) FOR UPDATE")
            .params(orderId, userId, userId).query { rs, _ ->
                LockedOrder(rs.getLong(1), rs.getLong(2), OrderStatus.valueOf(rs.getString(3)), rs.getLong(4), rs.getTimestamp(5).toInstant())
            }.optional().orElse(null)

    override fun userIdOf(orderId: Long) = db.sql("SELECT user_id FROM orders WHERE id = ?").param(orderId).query(Long::class.java).single()
    override fun paidAmount(orderId: Long) = db.sql("SELECT paid_amount FROM orders WHERE id = ?").param(orderId).query(Long::class.java).single()

    override fun startPaying(orderId: Long, attemptId: String, discount: Long, now: Instant) = db.sql(
        """UPDATE orders SET status = 'PAYING', active_attempt_id = ?, discount_amount = ?, paid_amount = total_amount - ?
           WHERE id = ? AND status = 'PENDING' AND pay_deadline > ?""",
    ).params(attemptId, discount, discount, orderId, now.ts()).update() == 1

    override fun expire(orderId: Long, now: Instant) =
        db.sql("UPDATE orders SET status = 'EXPIRED' WHERE id = ? AND status = 'PENDING' AND pay_deadline <= ?")
            .params(orderId, now.ts()).update() == 1

    override fun markPaid(orderId: Long, attemptId: String) =
        db.sql("UPDATE orders SET status = 'PAID' WHERE id = ? AND status = 'PAYING' AND active_attempt_id = ?")
            .params(orderId, attemptId).update() == 1

    override fun revertToPending(orderId: Long, attemptId: String): Boolean {
        val n = db.sql(
            """UPDATE orders SET status = 'PENDING', active_attempt_id = NULL, discount_amount = 0, paid_amount = total_amount
               WHERE id = ? AND status = 'PAYING' AND active_attempt_id = ?""",
        ).params(orderId, attemptId).update()
        if (n == 1) db.sql("UPDATE order_units SET discount = 0, paid = unit_price WHERE order_id = ?").param(orderId).update()
        return n == 1
    }

    override fun hold(orderId: Long) = db.sql("UPDATE orders SET status = 'HOLD' WHERE id = ? AND status = 'PAID'").param(orderId).update() == 1

    override fun markCanceled(orderId: Long, completedAt: Instant, fault: CancelFault?) {
        db.sql("UPDATE orders SET status = 'CANCELED', cancel_completed_at = ?, cancel_fault = ? WHERE id = ?")
            .params(completedAt.ts(), fault?.name, orderId).update()
    }

    override fun setCouponResult(orderId: Long, result: String?) {
        db.sql("UPDATE orders SET coupon_result = ? WHERE id = ?").params(result, orderId).update()
    }

    override fun expiredPendingIds(now: Instant): List<Long> =
        db.sql("SELECT id FROM orders WHERE status = 'PENDING' AND pay_deadline <= ?").param(now.ts()).query(Long::class.java).list()

    override fun pendingIds(userId: Long): List<Long> =
        db.sql("SELECT id FROM orders WHERE user_id = ? AND status = 'PENDING' ORDER BY id FOR UPDATE").param(userId).query(Long::class.java).list()

    override fun supersede(orderId: Long) =
        db.sql("UPDATE orders SET status = 'EXPIRED' WHERE id = ? AND status = 'PENDING'").param(orderId).update() == 1

    override fun orderedQuantities(orderId: Long): Map<Long, Int> =
        db.sql("SELECT product_id, SUM(quantity) FROM order_items WHERE order_id = ? GROUP BY product_id").param(orderId)
            .query { rs, _ -> rs.getLong(1) to rs.getInt(2) }.list().toMap()

    override fun heldIds(): List<Long> = db.sql("SELECT id FROM orders WHERE status = 'HOLD'").query(Long::class.java).list()

    // FOR UPDATE OF o: orders 행만 잠급니다(잠금 순서 orders → payment_attempts를 지키려고).
    override fun lockPaid(orderId: Long, userId: Long): PaidOrder? = db.sql(
        """SELECT a.id, a.payment_key, a.usage_id FROM orders o JOIN payment_attempts a ON a.id = o.active_attempt_id
           WHERE o.id = ? AND o.user_id = ? AND o.status = 'PAID' FOR UPDATE OF o""",
    ).params(orderId, userId).query { rs, _ -> PaidOrder(rs.getString(1), rs.getString(2), rs.getString(3)) }.optional().orElse(null)

    override fun lockHeld(orderId: Long): HeldOrder? = db.sql(
        """SELECT a.id, a.payment_key, a.usage_id,
             (SELECT COALESCE(SUM(u.paid), 0) FROM order_units u WHERE u.order_id = o.id AND u.canceled_at IS NULL)
           FROM orders o JOIN payment_attempts a ON a.id = o.active_attempt_id
           WHERE o.id = ? AND o.status = 'HOLD' FOR UPDATE OF o""",
    ).param(orderId).query { rs, _ -> HeldOrder(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)) }.optional().orElse(null)

    private fun unitsWhere(orderId: Long, active: Boolean) =
        db.sql("SELECT id, item_id, product_id, unit_price, paid FROM order_units WHERE order_id = ? ${if (active) "AND canceled_at IS NULL" else ""} ORDER BY id")
            .param(orderId).query { rs, _ -> OrderUnit(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)) }.list()

    override fun units(orderId: Long) = unitsWhere(orderId, active = false)
    override fun activeUnits(orderId: Long) = unitsWhere(orderId, active = true)

    override fun applyDiscounts(discounts: Map<Long, Long>) {
        discounts.forEach { (unitId, d) -> db.sql("UPDATE order_units SET discount = ?, paid = unit_price - ? WHERE id = ?").params(d, d, unitId).update() }
    }

    override fun cancelUnits(unitIds: List<Long>, now: Instant) {
        if (unitIds.isEmpty()) return
        db.sql("UPDATE order_units SET canceled_at = :t WHERE id IN (:ids)").param("t", now.ts()).param("ids", unitIds).update()
    }

    /** 상품 ID 순서로 한 줄씩: 주문 생성의 재고 차감(같은 순서)과 교착하지 않게. */
    override fun restockActiveUnits(orderId: Long) {
        db.sql("SELECT product_id, COUNT(*) FROM order_units WHERE order_id = ? AND canceled_at IS NULL GROUP BY product_id ORDER BY product_id")
            .param(orderId).query { rs, _ -> rs.getLong(1) to rs.getInt(2) }.list()
            .forEach { (productId, q) -> db.sql("UPDATE products SET stock = stock + ? WHERE id = ?").params(q, productId).update() }
    }

    override fun view(orderId: Long): Map<String, Any?>? {
        val o = db.sql(
            "SELECT id, user_id, status, total_amount, discount_amount, paid_amount, active_attempt_id, coupon_result FROM orders WHERE id = ?",
        ).param(orderId).query { rs, _ ->
            mapOf(
                "orderId" to rs.getLong(1), "userId" to rs.getLong(2), "status" to rs.getString(3),
                "totalAmount" to rs.getLong(4), "discountAmount" to rs.getLong(5), "paidAmount" to rs.getLong(6),
                "activeAttemptId" to rs.getString(7), "couponResult" to rs.getString(8),
            )
        }.optional().orElse(null) ?: return null
        val units = db.sql("SELECT id, item_id, unit_price, discount, paid, canceled_at IS NOT NULL FROM order_units WHERE order_id = ? ORDER BY id")
            .param(orderId).query { rs, _ ->
                mapOf("unitId" to rs.getLong(1), "itemId" to rs.getLong(2), "unitPrice" to rs.getLong(3),
                    "discount" to rs.getLong(4), "paid" to rs.getLong(5), "canceled" to rs.getBoolean(6))
            }.list()
        val attempts = db.sql("SELECT id, status, usage_id, amount FROM payment_attempts WHERE order_id = ? ORDER BY created_at")
            .param(orderId).query { rs, _ ->
                mapOf("attemptId" to rs.getString(1), "status" to rs.getString(2), "usageId" to rs.getString(3), "amount" to rs.getObject(4))
            }.list()
        return o + mapOf("units" to units, "attempts" to attempts)
    }
}
