package com.daon.commerce.order.product.infra

import com.daon.commerce.order.product.application.SearchProductsByDatabaseService
import com.daon.commerce.order.product.application.dto.SearchProductsQuery
import com.daon.commerce.order.product.domain.ProductSearchStrategy
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.SqlInterceptor
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class ProductSearchPlanIT : AbstractIntegrationTest() {
    @Autowired lateinit var searchProductsByDatabaseService: SearchProductsByDatabaseService

    private data class PlanRow(
        val table: String?,
        val type: String?,
        val key: String?,
        val selectType: String?,
    )

    private fun seed(products: Int) {
        (1..products).chunked(SEED_CHUNK).forEach { chunk ->
            val values = chunk.joinToString(",") { index -> "('검색 상품 $index', 'cat-001', 1000, 'ON_SALE', 1)" }
            orderDatabase
                .sql("INSERT INTO products (name, category, representative_amount, status, version) VALUES $values")
                .update()
        }
        orderDatabase
            .sql(
                """
                INSERT INTO skus (product_id, price_amount, stock, status, product_status)
                SELECT id, representative_amount, IF(id % 10 = 0, 0, 5), 'ON_SALE', status FROM products
                """.trimIndent(),
            ).update()
        orderDatabase.sql("ANALYZE TABLE products").query().listOfRows()
        orderDatabase.sql("ANALYZE TABLE skus").query().listOfRows()
    }

    @Test
    fun `폴백 검색은 상품을 id 역순으로 돌며 재고 조건을 SKU의 상품 id 유일 키로 찾는다`() {
        seed(PRODUCTS)

        val (_, captured) = SqlInterceptor.recordingFirst(Regex("max\\(", RegexOption.IGNORE_CASE)) {
            searchProductsByDatabaseService(
                SearchProductsQuery(
                    keyword = "검색 상품 1",
                    strategy = ProductSearchStrategy.LIKE,
                    category = null,
                    minPrice = null,
                    maxPrice = null,
                    before = null,
                    size = PAGE_SIZE,
                ),
            )
        }

        val sql = checkNotNull(captured)
        val plan = orderDatabase
            .sql("EXPLAIN ${literals(sql)}")
            .query { resultSet, _ ->
                PlanRow(
                    table = resultSet.getString("table"),
                    type = resultSet.getString("type"),
                    key = resultSet.getString("key"),
                    selectType = resultSet.getString("select_type"),
                )
            }.list()
        plan.map { row -> row.selectType } shouldBe listOf("PRIMARY", "DEPENDENT SUBQUERY")
        val skuRow = plan.single { row -> row.selectType == "DEPENDENT SUBQUERY" }
        skuRow.type shouldBe "ref"
        skuRow.key shouldBe "uk_skus_product_id_first_option_value_second_option_value"
    }

    private fun literals(sql: String): String {
        val values = listOf("'ON_SALE'", "'ON_SALE'", "0", "'%검색 상품 1%'", "$PAGE_SIZE")
        var rest = sql
        values.forEach { value -> rest = rest.replaceFirst("?", value) }
        return rest
    }

    companion object {
        private const val PRODUCTS = 3_000
        private const val SEED_CHUNK = 500
        private const val PAGE_SIZE = 20
    }
}
