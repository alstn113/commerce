package commerce.order

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

data class CartLine(val productId: Long, val name: String, val price: Long, val quantity: Int)

@Service
class OrderService(
    private val db: JdbcClient,
    private val clock: Clock,
    private val props: CommerceProps,
    private val outbox: Outbox,
    private val tx: TransactionTemplate,
    private val events: Events,
) {
    private val log = org.slf4j.LoggerFactory.getLogger(javaClass)
    // ---- 상품 · 장바구니 ----

    @Transactional
    fun createProduct(name: String, price: Long, stock: Int): Long {
        require(price > 0 && stock >= 0)
        db.sql("INSERT INTO products(name, price, stock) VALUES (?, ?, ?)").params(name, price, stock).update()
        return db.sql("SELECT LAST_INSERT_ID()").query(Long::class.java).single()
    }

    fun changePrice(productId: Long, price: Long) {
        db.sql("UPDATE products SET price = ? WHERE id = ?").params(price, productId).update()
    }

    fun addToCart(userId: Long, productId: Long, quantity: Int) {
        require(quantity > 0)
        db.sql(
            """INSERT INTO cart_items(user_id, product_id, quantity) VALUES (?, ?, ?)
               ON DUPLICATE KEY UPDATE quantity = quantity + VALUES(quantity)""",
        ).params(userId, productId, quantity).update()
    }

    fun setCartQuantity(userId: Long, productId: Long, quantity: Int) {
        if (quantity <= 0) return removeFromCart(userId, productId)
        db.sql("UPDATE cart_items SET quantity = ? WHERE user_id = ? AND product_id = ?").params(quantity, userId, productId).update()
    }

    fun removeFromCart(userId: Long, productId: Long) {
        db.sql("DELETE FROM cart_items WHERE user_id = ? AND product_id = ?").params(userId, productId).update()
    }

    /** 가격은 장바구니에 없고 항상 지금 상품 가격입니다. */
    fun cart(userId: Long): List<CartLine> =
        db.sql(
            """SELECT p.id, p.name, p.price, c.quantity FROM cart_items c JOIN products p ON p.id = c.product_id
               WHERE c.user_id = ? ORDER BY p.id""",
        ).param(userId).query { rs, _ -> CartLine(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getInt(4)) }.list()

    // ---- 주문 ----

    /** 장바구니 → 주문 PENDING. 가격은 이 순간 스냅샷, 재고는 조건부 UPDATE로 차감(모자라면 전체 롤백). */
    @Transactional
    fun placeOrder(userId: Long): Long {
        val lines = cart(userId)
        if (lines.isEmpty()) throw ApiException(400, "CART_EMPTY")
        lines.forEach { l ->
            val n = db.sql("UPDATE products SET stock = stock - ? WHERE id = ? AND stock >= ?")
                .params(l.quantity, l.productId, l.quantity).update()
            if (n == 0) throw ApiException(409, "OUT_OF_STOCK")
        }
        val now = clock.instant()
        val total = lines.sumOf { it.price * it.quantity }
        db.sql("INSERT INTO orders(user_id, status, total_amount, paid_amount, pay_deadline, created_at) VALUES (?, 'PENDING', ?, ?, ?, ?)")
            .params(userId, total, total, now.plus(props.payLimit).ts(), now.ts()).update()
        val orderId = db.sql("SELECT LAST_INSERT_ID()").query(Long::class.java).single()
        lines.forEach { l ->
            db.sql("INSERT INTO order_items(order_id, product_id, unit_price, quantity) VALUES (?, ?, ?, ?)")
                .params(orderId, l.productId, l.price, l.quantity).update()
            val itemId = db.sql("SELECT LAST_INSERT_ID()").query(Long::class.java).single()
            repeat(l.quantity) {
                db.sql("INSERT INTO order_units(order_id, item_id, product_id, unit_price, paid) VALUES (?, ?, ?, ?, ?)")
                    .params(orderId, itemId, l.productId, l.price, l.price).update()
            }
        }
        db.sql("DELETE FROM cart_items WHERE user_id = ?").param(userId).update()
        return orderId
    }

    /**
     * 미결제 만료 배치. 51 §4-2: PENDING → EXPIRED 조건부 전이. 이미 PAYING이면 0행이라 건드리지 않습니다.
     * 그래서 "만료로 쿠폰을 푼 뒤 승인이 나는" 일이 없습니다.
     */
    fun expireUnpaid(): Int {
        val now = clock.instant()
        val ids = db.sql("SELECT id FROM orders WHERE status = 'PENDING' AND pay_deadline <= ?")
            .param(now.ts()).query(Long::class.java).list()
        return ids.count { id -> runCatching { expireOne(id, now) }.getOrElse { log.warn("expire {} failed, next round", id, it); false } }
    }

    private fun expireOne(id: Long, now: java.time.Instant): Boolean =
            tx.execute {
                val n = db.sql("UPDATE orders SET status = 'EXPIRED' WHERE id = ? AND status = 'PENDING' AND pay_deadline <= ?")
                    .params(id, now.ts()).update()
                if (n == 1) {
                    restockAll(id)
                    events.record(id, "ORDER_EXPIRED")
                    // PAYING에 못 간 시도(예약 중·결제창 대기): 쿠폰 응답을 받았든 못 받았든 해제를 보냅니다(묘비가 늦은 예약을 막음).
                    // 결제창에서 인증까지 했어도 confirm을 부르지 않았으니 토스에서는 돈이 나가지 않습니다.
                    db.sql("SELECT id, usage_id, status FROM payment_attempts WHERE order_id = ? AND status IN ('RESERVING', 'READY')")
                        .param(id).query { rs, _ -> Triple(rs.getString(1), rs.getString(2), rs.getString(3)) }.list()
                        .forEach { (attemptId, usageId, st) -> releaseAttempt(id, attemptId, usageId, st, "EXPIRED_UNPAID") }
                }
                n == 1
            }!!

    /** from 상태인 시도만 RELEASING으로 옮기고 해제를 보냅니다. 경쟁하는 두 경로 중 한쪽만 outbox에 씁니다. */
    fun releaseAttempt(orderId: Long, attemptId: String, usageId: String?, from: String, reason: String) {
        val to = if (usageId == null) "CLOSED" else "RELEASING"
        val n = db.sql("UPDATE payment_attempts SET status = ?, updated_at = ? WHERE id = ? AND status = ?")
            .params(to, clock.instant().ts(), attemptId, from).update()
        if (n == 1 && usageId != null) outbox.enqueue(orderId, "release", usageId, mapOf("reason" to reason, "seq" to 3))
    }

    fun restockAll(orderId: Long) {
        db.sql(
            """UPDATE products p JOIN (SELECT product_id, COUNT(*) q FROM order_units
                 WHERE order_id = ? AND canceled_at IS NULL GROUP BY product_id) u ON u.product_id = p.id
               SET p.stock = p.stock + u.q""",
        ).param(orderId).update()
    }

    fun order(orderId: Long): Map<String, Any?> {
        val o = db.sql(
            "SELECT id, user_id, status, total_amount, discount_amount, paid_amount, active_attempt_id, coupon_result FROM orders WHERE id = ?",
        ).param(orderId).query { rs, _ ->
            mapOf(
                "orderId" to rs.getLong(1), "userId" to rs.getLong(2), "status" to rs.getString(3),
                "totalAmount" to rs.getLong(4), "discountAmount" to rs.getLong(5), "paidAmount" to rs.getLong(6),
                "activeAttemptId" to rs.getString(7), "couponResult" to rs.getString(8),
            )
        }.optional().orElseThrow { ApiException(404, "ORDER_NOT_FOUND") }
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

/**
 * 51 §5 부분 취소 안분. 수량별로 비례 할인액을 원 단위 내림하고, 남은 원은 소수 잔여가 큰 수량부터 1원씩(동률은 앞 수량부터).
 * 합계는 정확히 discount이고, 각 수량의 할인은 그 가격을 넘지 않습니다(내림 + 최대 1원 ≤ 올림 ≤ 가격).
 */
object DiscountAllocator {
    fun allocate(prices: List<Long>, discount: Long): List<Long> {
        val total = prices.sum()
        require(discount in 0..total) { "discount $discount > total $total" }
        if (discount == 0L) return prices.map { 0L }
        val result = prices.map { it * discount / total }.toMutableList()
        val remainder = prices.map { it * discount % total }
        var left = discount - result.sum()
        prices.indices.sortedWith(compareByDescending<Int> { remainder[it] }.thenBy { it }).forEach { i ->
            if (left > 0 && remainder[i] > 0) { result[i]++; left-- }
        }
        check(left == 0L)
        return result
    }
}
