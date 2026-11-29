package com.daon.commerce.order.ordering.infra

import com.daon.commerce.order.cart.application.dto.AddCartItemCommand
import com.daon.commerce.order.ordering.application.dto.PlaceOrderCommand
import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.product.application.dto.ChangeSkuCommand
import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.SqlInterceptor
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate

class SkuLockPlanIT : AbstractIntegrationTest() {
    @Autowired lateinit var orderRepository: OrderRepository

    @Autowired lateinit var transactionTemplate: TransactionTemplate

    private data class Plan(val type: String?, val key: String?, val extra: String)

    private fun capture(pattern: Regex, block: () -> Unit): String {
        val (_, sql) = SqlInterceptor.recordingFirst(pattern, block)
        return checkNotNull(sql) { "$pattern 에 맞는 SQL이 실행되지 않음" }
    }

    private fun literalIds(sql: String, values: List<Any>): String {
        var rest = sql
        values.forEach { value -> rest = rest.replaceFirst("?", value.toString()) }
        return rest
    }

    private fun planOf(sql: String): Plan {
        return orderDatabase
            .sql("EXPLAIN $sql")
            .query { resultSet, _ ->
                Plan(
                    type = resultSet.getString("type"),
                    key = resultSet.getString("key"),
                    extra = resultSet.getString("Extra") ?: "",
                )
            }.single()
    }

    private fun reversedProduct(): List<Long> {
        return productWithSkus(
            skus = listOf("z", "y", "x", "w").map { value ->
                NewSku(price = 1_000, stock = 100, firstOptionValue = value)
            },
            optionNames = listOf("옵션"),
        ).skuIds
    }

    @Test
    fun `주문과 관리자의 SKU 잠금 SQL은 PRIMARY 범위로 읽고 정렬을 따로 하지 않는다`() {
        val skuIds = reversedProduct()
        val optionOrder = orderDatabase
            .sql(
                "SELECT id FROM skus WHERE product_id = (SELECT product_id FROM skus WHERE id = ?) ORDER BY first_option_value",
            )
            .param(skuIds.first())
            .query(Long::class.java)
            .list()
        optionOrder shouldBe skuIds.reversed()
        seedOtherSkus()
        skuIds.forEach { skuId -> addCartItemService(AddCartItemCommand(userId = 1, skuId = skuId, quantity = 1)) }

        val skuLock = Regex("from skus\\s+force index \\(primary\\)[\\s\\S]*for update", RegexOption.IGNORE_CASE)
        val orderLockSql = capture(skuLock) { placeOrderService(PlaceOrderCommand(userId = 1)) }
        val adminLockSql = capture(skuLock) {
            changeSkuService(
                ChangeSkuCommand(productId = productIdOf(skuIds.first()), skuId = skuIds.first(), price = 2_000),
            )
        }

        listOf(orderLockSql, adminLockSql).forEach { sql ->
            // 왜: FORCE INDEX (PRIMARY) 범위 읽기는 ORDER BY 없이도 같은 계획이라 EXPLAIN으로는 정렬 절 삭제를 못 잡습니다
            sql shouldContain Regex("order\\s+by\\s+id\\s+for\\s+update", RegexOption.IGNORE_CASE)
            val plan = planOf(literalIds(sql, skuIds))
            plan.type shouldBe "range"
            plan.key shouldBe "PRIMARY"
            plan.extra shouldNotContain "filesort"
        }
    }

    @Test
    fun `기존 PENDING 주문을 잠그는 SQL은 PRIMARY 범위로 읽고 소유자와 상태를 다시 거른다`() {
        val orderIds = (1..3).map { index ->
            orderDatabase
                .sql(
                    """
                    INSERT INTO orders (
                        user_id, status, total_amount, discount_amount, paid_amount,
                        pay_deadline, created_at, item_count, representative_name
                    ) VALUES (1, 'PENDING', 1000, 0, 1000, '2099-01-01 00:00:00', '2026-11-01 00:00:00', 1, '시드$index')
                    """.trimIndent(),
                ).update()
            orderDatabase.sql("SELECT MAX(id) FROM orders").query(Long::class.java).single()
        }

        var locked = emptyList<Long>()
        val pendingLock = Regex("from orders\\s+force index \\(primary\\)[\\s\\S]*for update", RegexOption.IGNORE_CASE)
        val sql = capture(pendingLock) {
            locked = checkNotNull(transactionTemplate.execute { orderRepository.lockPendingIds(1) })
        }

        locked shouldBe orderIds
        val plan = planOf(literalIds(sql, orderIds + 1L))
        plan.type shouldBe "range"
        plan.key shouldBe "PRIMARY"
        plan.extra shouldNotContain "filesort"
    }

    private fun seedOtherSkus() {
        (1..OTHER_SKUS).chunked(SEED_CHUNK).forEach { chunk ->
            val values = chunk.joinToString(",") { index -> "(999999, '채움$index', '', 1000, 1, 'ON_SALE', 'ON_SALE')" }
            orderDatabase
                .sql(
                    """
                    INSERT INTO skus (
                        product_id, first_option_value, second_option_value, price_amount, stock, status, product_status
                    ) VALUES $values
                    """.trimIndent(),
                ).update()
        }
        orderDatabase.sql("ANALYZE TABLE skus").query().listOfRows()
    }

    private fun productIdOf(skuId: Long): Long {
        return orderDatabase.sql(
            "SELECT product_id FROM skus WHERE id = ?",
        ).param(skuId).query(Long::class.java).single()
    }

    companion object {
        private const val OTHER_SKUS = 3_000
        private const val SEED_CHUNK = 500
    }
}
