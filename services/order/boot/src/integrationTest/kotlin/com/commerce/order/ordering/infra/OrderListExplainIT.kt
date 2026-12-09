package com.commerce.order.ordering.infra

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.ordering.domain.OrderStatus
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.io.File

class OrderListExplainIT : OrderIntegrationTest() {
    @Autowired lateinit var orderRepository: OrderRepository

    private data class Plan(
        val type: String?,
        val key: String?,
        val rows: Long,
        val extra: String,
    )

    private data class Scenario(
        val label: String,
        val userId: Long,
        val expectedReturned: Int,
        val before: Long? = null,
        val status: OrderStatus? = null,
    )

    private data class Measure(
        val label: String,
        val plan: Plan,
        val accessedRows: Long,
        val returnedRows: Int,
    )

    private val report = StringBuilder()

    private var nextCheckoutId = 1L

    private fun insertOrders(userId: Long, count: Int, statusOf: (Int) -> String) {
        (0 until count).chunked(SEED_CHUNK).forEach { chunk ->
            val values = chunk.joinToString(",") { index ->
                "($userId,${nextCheckoutId++},'${statusOf(
                    index,
                )}',1000,0,1000,'2026-11-02 00:00:00','2026-11-01 00:00:00',1,'시드')"
            }
            orderDatabase
                .sql(
                    """
                    INSERT INTO orders (
                        user_id, checkout_id, status, total_amount, discount_amount, amount_after_discount,
                        payment_start_deadline, created_at, line_item_count, representative_name
                    ) VALUES $values
                    """.trimIndent(),
                ).update()
        }
    }

    private fun evenlySpread(index: Int): String {
        return when (index % 100) {
            in 0..59 -> "PAID"
            in 60..89 -> "EXPIRED"
            in 90..97 -> "CANCELED"
            98 -> "HOLD"
            else -> "PENDING"
        }
    }

    private fun seed() {
        insertOrders(userId = EVEN_USER, count = HEAVY_ORDERS, statusOf = ::evenlySpread)
        insertOrders(userId = CLUSTERED_USER, count = HEAVY_ORDERS) { index ->
            if (index < CLUSTERED_HOLDS) "HOLD" else "PAID"
        }
        (FIRST_NORMAL_USER until FIRST_NORMAL_USER + NORMAL_USERS).forEach { userId ->
            insertOrders(userId = userId, count = NORMAL_ORDERS) { index -> evenlySpread(index * NORMAL_ORDERS) }
        }
        orderDatabase.sql("ANALYZE TABLE orders").query().listOfRows()
    }

    private fun minIdOf(userId: Long): Long {
        return orderDatabase
            .sql("SELECT MIN(id) FROM orders WHERE user_id = ?")
            .param(userId)
            .query(Long::class.java)
            .single()
    }

    private fun generatedSelect(
        including: String = "%from orders%",
        excluding: String = "%performance_schema%",
        block: () -> Unit,
    ): String {
        orderDatabase.sql("TRUNCATE TABLE performance_schema.events_statements_history").update()
        block()
        return orderDatabase
            .sql(
                """
                SELECT SQL_TEXT FROM performance_schema.events_statements_history
                WHERE SQL_TEXT LIKE ? AND SQL_TEXT NOT LIKE ?
                ORDER BY TIMER_START DESC
                LIMIT 1
                """.trimIndent(),
            ).params(including, excluding)
            .query(String::class.java)
            .single()
    }

    private fun planOf(sql: String): Plan {
        return orderDatabase
            .sql("EXPLAIN $sql")
            .query { resultSet, _ ->
                Plan(
                    type = resultSet.getString("type"),
                    key = resultSet.getString("key"),
                    rows = resultSet.getLong("rows"),
                    extra = resultSet.getString("Extra") ?: "",
                )
            }.single()
    }

    private fun measure(label: String, sql: String): Measure {
        val analyzed = orderDatabase.sql("EXPLAIN ANALYZE $sql").query(String::class.java).single()
        val deepest = ACTUAL_ROWS.findAll(analyzed).last()
        val measured = Measure(
            label = label,
            plan = planOf(sql),
            accessedRows = deepest.groupValues[1].toLong() * deepest.groupValues[2].toLong(),
            returnedRows = orderDatabase
                .sql(sql)
                .query { resultSet, _ -> resultSet.getLong(1) }
                .list()
                .size,
        )
        report.appendLine(
            "| $label | ${measured.plan.type} | ${measured.plan.key} | ${measured.plan.rows} | " +
                "${measured.accessedRows} | ${measured.returnedRows} | ${measured.plan.extra} |",
        )
        return measured
    }

    private fun page(scenario: Scenario): Measure {
        val sql = generatedSelect(including = "%force index%") {
            orderPage(
                userId = scenario.userId,
                before = scenario.before,
                size = PAGE_SIZE,
                status = scenario.status,
            )
        }
        return measure(label = scenario.label, sql = sql).also { measured ->
            measured.plan.key shouldBe if (scenario.status == null) USER_ID_ID_INDEX else USER_ID_STATUS_INDEX
            measured.returnedRows shouldBe scenario.expectedReturned
        }
    }

    private fun writeReport(name: String) {
        File("build/$name").also { file -> file.parentFile.mkdirs() }.writeText(report.toString())
    }

    private fun Measure.shouldReadOnlyWhatItReturns(ratio: Long) {
        plan.extra shouldNotContain "filesort"
        if (returnedRows > 0) {
            (accessedRows <= ratio * returnedRows) shouldBe true
        } else {
            (accessedRows <= EMPTY_PAGE_LIMIT) shouldBe true
        }
    }

    private fun unfilteredScenarios(evenOldest: Long, deep: Long): List<Scenario> {
        return listOf(
            Scenario(label = "① 상태 없음, 첫 쪽(사용자 1)", userId = EVEN_USER, expectedReturned = FULL_PAGE),
            Scenario(
                label = "① 상태 없음, 깊은 쪽(사용자 1)",
                userId = EVEN_USER,
                expectedReturned = FULL_PAGE,
                before = deep,
            ),
            Scenario(
                label = "① 상태 없음, 빈 쪽(사용자 1)",
                userId = EVEN_USER,
                expectedReturned = 0,
                before = evenOldest,
            ),
        )
    }

    private fun paidScenarios(evenOldest: Long, deep: Long): List<Scenario> {
        return listOf(
            Scenario(
                label = "② PAID, 첫 쪽(사용자 1)",
                userId = EVEN_USER,
                expectedReturned = FULL_PAGE,
                status = OrderStatus.PAID,
            ),
            Scenario(
                label = "② PAID, 깊은 쪽(사용자 1)",
                userId = EVEN_USER,
                expectedReturned = FULL_PAGE,
                before = deep,
                status = OrderStatus.PAID,
            ),
            Scenario(
                label = "② PAID, 빈 쪽(사용자 1)",
                userId = EVEN_USER,
                expectedReturned = 0,
                before = evenOldest,
                status = OrderStatus.PAID,
            ),
        )
    }

    private fun rareStatusScenarios(evenOldest: Long, clusteredOldest: Long, deep: Long): List<Scenario> {
        return listOf(
            Scenario(
                label = "② HOLD 고르게, 첫 쪽(사용자 1)",
                userId = EVEN_USER,
                expectedReturned = FULL_PAGE,
                status = OrderStatus.HOLD,
            ),
            Scenario(
                label = "② HOLD 고르게, 깊은 쪽(사용자 1)",
                userId = EVEN_USER,
                expectedReturned = HOLD_IN_DEEP_RANGE,
                before = deep,
                status = OrderStatus.HOLD,
            ),
            Scenario(
                label = "② HOLD 고르게, 빈 쪽(사용자 1)",
                userId = EVEN_USER,
                expectedReturned = 0,
                before = evenOldest,
                status = OrderStatus.HOLD,
            ),
            Scenario(
                label = "② HOLD 오래된 ID에 몰림, 첫 쪽(사용자 2)",
                userId = CLUSTERED_USER,
                expectedReturned = FULL_PAGE,
                status = OrderStatus.HOLD,
            ),
            Scenario(
                label = "② HOLD 오래된 ID에 몰림, 빈 쪽(사용자 2)",
                userId = CLUSTERED_USER,
                expectedReturned = 0,
                before = clusteredOldest,
                status = OrderStatus.HOLD,
            ),
            Scenario(
                label = "② PENDING 없음, 빈 쪽(사용자 2)",
                userId = CLUSTERED_USER,
                expectedReturned = 0,
                status = OrderStatus.PENDING,
            ),
        )
    }

    @Test
    fun `목록 쿼리는 filesort 없이 반환한 행 수만큼만 읽는다`() {
        seed()
        report.appendLine("| 쿼리 | type | key | 추정 rows | 접근 행 | 반환 행 | Extra |")
        report.appendLine("|---|---|---|---|---|---|---|")
        val evenOldest = minIdOf(EVEN_USER)
        val clusteredOldest = minIdOf(CLUSTERED_USER)
        val deep = evenOldest + DEEP_OFFSET

        val unfiltered = unfilteredScenarios(evenOldest = evenOldest, deep = deep).map { scenario -> page(scenario) }
        val filtered = (
            paidScenarios(evenOldest = evenOldest, deep = deep) +
                rareStatusScenarios(evenOldest = evenOldest, clusteredOldest = clusteredOldest, deep = deep)
            ).map { scenario -> page(scenario) }
        val rowsSql = generatedSelect(including = "%from orders%", excluding = "%force index%") {
            orderPage(userId = EVEN_USER, size = PAGE_SIZE)
        }
        val rows = measure(label = "행 읽기(위 쪽의 PK 조회)", sql = rowsSql)
        writeReport("order-list-explain.md")

        rows.plan.key shouldBe "PRIMARY"
        rows.returnedRows shouldBe FULL_PAGE
        (rows.accessedRows <= FULL_PAGE) shouldBe true

        unfiltered.forEach { measure -> measure.shouldReadOnlyWhatItReturns(1) }
        filtered.forEach { measure -> measure.shouldReadOnlyWhatItReturns(2) }
    }

    @Test
    fun `목록의 두 SQL 모두 토큰 소유자 조건을 건다`() {
        val productId = product(1_000)
        orderOf(OWNER, productId to 1)
        orderOf(STRANGER, productId to 1)
        val idSql = generatedSelect(including = "%force index%") {
            orderPage(userId = OWNER, size = PAGE_SIZE, status = OrderStatus.PENDING)
        }
        val rowsSql = generatedSelect(including = "%from orders%", excluding = "%force index%") {
            orderPage(userId = OWNER, size = PAGE_SIZE)
        }

        val ownerCondition = Regex("user_id\\s*=\\s*$OWNER\\b")
        ownerCondition.containsMatchIn(idSql) shouldBe true
        ownerCondition.containsMatchIn(rowsSql) shouldBe true
    }

    @Test
    fun `새 인덱스를 더해도 기존 잠금·만료·보류 쿼리의 계획은 그대로다`() {
        seed()
        val lockSql = generatedSelect(including = "%force index (idx_orders_user_id_status)%") {
            transactionTemplate.execute { orderRepository.lockPendingIds(EVEN_USER) }
        }
        val expirySql = generatedSelect { orderRepository.findExpiredPendingIds(TestClock.instant(), EXPIRY_LIMIT) }
        val heldSql = generatedSelect { orderRepository.findHeldIds() }
        val queries = mapOf("③ 승인 시작과 겹치는 PENDING 후보 쿼리" to lockSql, "만료 후보" to expirySql, "보류 후보" to heldSql)

        val withIndex = queries.mapValues { (_, sql) -> planOf(sql) }
        orderDatabase.sql("ALTER TABLE orders DROP INDEX idx_orders_user_id_id").update()
        val withoutIndex = try {
            orderDatabase.sql("ANALYZE TABLE orders").query().listOfRows()
            queries.mapValues { (_, sql) -> planOf(sql) }
        } finally {
            orderDatabase.sql("ALTER TABLE orders ADD KEY idx_orders_user_id_id (user_id, id)").update()
            orderDatabase.sql("ANALYZE TABLE orders").query().listOfRows()
        }

        report.appendLine("| 쿼리 | 인덱스 추가 전 | 인덱스 추가 후 |")
        report.appendLine("|---|---|---|")
        queries.keys.forEach { name ->
            report.appendLine("| $name | ${withoutIndex.getValue(name)} | ${withIndex.getValue(name)} |")
        }
        writeReport("order-list-index-plans.md")

        queries.keys.forEach { name ->
            withIndex.getValue(name).copy(rows = 0) shouldBe withoutIndex.getValue(name).copy(rows = 0)
        }
        withIndex.getValue("③ 승인 시작과 겹치는 PENDING 후보 쿼리").key shouldBe "idx_orders_user_id_status"
    }

    companion object {
        private val ACTUAL_ROWS = Regex("""actual time=[\d.]+\.\.[\d.]+ rows=(\d+) loops=(\d+)""")
        private const val EVEN_USER = 1L
        private const val CLUSTERED_USER = 2L
        private const val FIRST_NORMAL_USER = 3L
        private const val NORMAL_USERS = 1_000L
        private const val NORMAL_ORDERS = 10
        private const val HEAVY_ORDERS = 10_000
        private const val CLUSTERED_HOLDS = 100
        private const val SEED_CHUNK = 1_000
        private const val PAGE_SIZE = 20
        private const val DEEP_OFFSET = 1_000L
        private const val EMPTY_PAGE_LIMIT = 10L
        private const val EXPIRY_LIMIT = 500
        private const val FULL_PAGE = PAGE_SIZE + 1
        private const val HOLD_IN_DEEP_RANGE = 10
        private const val OWNER = 7L
        private const val STRANGER = 8L
        private const val USER_ID_ID_INDEX = "idx_orders_user_id_id"
        private const val USER_ID_STATUS_INDEX = "idx_orders_user_id_status"
    }
}
