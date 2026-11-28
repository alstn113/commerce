package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ChangeSkuCommand
import com.daon.commerce.order.product.application.dto.LookupProductsQuery
import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.order.product.application.dto.ProductQuery
import com.daon.commerce.order.product.application.dto.SearchProductsQuery
import com.daon.commerce.order.product.domain.ProductSearchStrategy
import com.daon.commerce.order.product.domain.SkuStatus
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.SqlInterceptor
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ProductReadSnapshotIT : AbstractIntegrationTest() {
    @Autowired lateinit var getProductService: GetProductService

    @Autowired lateinit var lookupProductsService: LookupProductsService

    @Autowired lateinit var searchProductsByDatabaseService: SearchProductsByDatabaseService

    private fun duringRead(pattern: Regex, skipping: Int = 0, change: () -> Any) {
        SqlInterceptor.beforeNext(pattern) {
            if (skipping > 0) {
                duringRead(pattern, skipping - 1, change)
            } else {
                val pool = Executors.newSingleThreadExecutor()
                try {
                    pool.submit<Any> { change() }.get(30, TimeUnit.SECONDS)
                } finally {
                    pool.shutdown()
                }
            }
        }
    }

    private fun productRepresentativeAmount(productId: Long): Long {
        return orderDatabase
            .sql("SELECT representative_amount FROM products WHERE id = ?")
            .param(productId)
            .query(Long::class.java)
            .single()
    }

    @Test
    fun `상세는 대표가를 읽은 뒤 관리자가 가장 싼 SKU를 중지해도 읽은 시점의 SKU 목록과 같이 돌려준다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 10_000, stock = 3, firstOptionValue = "빨강", secondOptionValue = "M"),
                NewSku(price = 20_000, stock = 3, firstOptionValue = "파랑", secondOptionValue = "M"),
            ),
        )
        val (red, blue) = created.skuIds
        duringRead(Regex("from skus")) {
            changeSkuService(ChangeSkuCommand(productId = created.productId, skuId = red, status = SkuStatus.SUSPENDED))
        }

        val detail = getProductService(ProductQuery(created.productId))

        detail.product.price shouldBe 10_000L
        detail.skus.map { sku -> sku.skuId } shouldBe listOf(red, blue)
        productRepresentativeAmount(created.productId) shouldBe 20_000L
    }

    @Test
    fun `상세의 품절은 읽은 SKU 목록에서 계산해 상품과 SKU가 서로 다른 답을 하지 않는다`() {
        val created = productWithSkus(
            skus = listOf(NewSku(price = 10_000, stock = 1)),
            optionNames = emptyList(),
        )
        val customer = 1L
        duringRead(Regex("from skus"), skipping = 1) {
            orderOf(customer, created.productId to 1)
        }

        val detail = getProductService(ProductQuery(created.productId))

        detail.product.stock shouldBe 1
        detail.skus.single().soldOut shouldBe false
    }

    @Test
    fun `내부 조회는 상품 행을 읽은 뒤 관리자가 SKU를 바꿔도 같은 시점의 가격과 재고를 돌려준다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 10_000, stock = 5, firstOptionValue = "빨강", secondOptionValue = "M"),
                NewSku(price = 20_000, stock = 5, firstOptionValue = "파랑", secondOptionValue = "M"),
            ),
        )
        duringRead(Regex("sum\\(", RegexOption.IGNORE_CASE)) {
            changeSkuService(
                ChangeSkuCommand(
                    productId = created.productId,
                    skuId = created.skuIds.first(),
                    status = SkuStatus.SUSPENDED,
                ),
            )
        }

        val found = lookupProductsService(LookupProductsQuery(listOf(created.productId))).single()

        found.price shouldBe 10_000L
        found.stock shouldBe 10
        productRepresentativeAmount(created.productId) shouldBe 20_000L
    }

    @Test
    fun `DB 폴백 검색은 재고가 있는 후보를 고른 뒤 마지막 재고가 팔려도 같은 시점의 재고를 돌려준다`() {
        val productId = product(10_000, stock = 1, name = "스냅샷 워치")
        duringRead(Regex("sum\\(", RegexOption.IGNORE_CASE)) {
            orderOf(1, productId to 1)
        }

        val page = searchProductsByDatabaseService(
            SearchProductsQuery(
                keyword = "스냅샷",
                strategy = ProductSearchStrategy.LIKE,
                category = null,
                minPrice = null,
                maxPrice = null,
                before = null,
                size = 20,
            ),
        )

        page.items.single().stock shouldBe 1
        stock(productId) shouldBe 0
    }
}
