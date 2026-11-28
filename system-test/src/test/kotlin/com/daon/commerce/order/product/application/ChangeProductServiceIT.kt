package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ChangeProductCommand
import com.daon.commerce.order.product.application.exception.ProductNotFoundException
import com.daon.commerce.order.product.application.exception.ProductVersionConflictException
import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.TestClock
import com.daon.commerce.system.support.toTimestamp
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import java.time.Duration
import java.util.UUID

class ChangeProductServiceIT : AbstractIntegrationTest() {
    @Test
    fun `상품을 바꾸면 version이 1 오르고 같은 트랜잭션에 사건이 남는다`() {
        val productId = product(10_000)
        productVersion(productId) shouldBe 1

        val changed = changeProductService(
            ChangeProductCommand(
                productId = productId,
                name = "새 이름",
                price = 12_000,
            ),
        )

        changed.version shouldBe 2
        changed.price shouldBe 12_000
        productVersion(productId) shouldBe 2
        val events = productEvents(productId)
        events.map { event -> event["version"].asLong() } shouldBe listOf(1L, 2L)
        events.map { event -> event["type"].asString() } shouldBe listOf("PRODUCT_CREATED", "PRODUCT_UPDATED")
        events.last()["data"]["name"].asString() shouldBe "새 이름"
        events.last()["data"]["price"].asLong() shouldBe 12_000
        events.last()["data"]["status"].asString() shouldBe "ON_SALE"
    }

    @Test
    fun `사건 기록이 실패하면 상품 변경도 롤백된다`() {
        val productId = product(10_000)
        val now = TestClock.instant().toTimestamp()
        orderDatabase
            .sql(
                """
                INSERT INTO product_events
                    (event_id, product_id, version, type, payload, status, next_attempt_at, created_at)
                VALUES (?, ?, 2, 'PRODUCT_UPDATED', '{}', 'PUBLISHED', ?, ?)
                """.trimIndent(),
            ).params(UUID.randomUUID().toString(), productId, now, now)
            .update()

        shouldThrow<DataIntegrityViolationException> {
            changeProductService(
                ChangeProductCommand(
                    productId = productId,
                    price = 12_000,
                ),
            )
        }

        productVersion(productId) shouldBe 1
        priceOf(productId) shouldBe 10_000
    }

    @Test
    fun `같은 상품을 동시에 바꿔도 version은 건너뜀 없이 오르고 사건 순서와 같다`() {
        val productId = product(10_000)

        val changed = concurrently(THREAD_COUNT) { index ->
            changeProductService(
                ChangeProductCommand(
                    productId = productId,
                    price = 20_000L + index,
                ),
            )
        }

        changed.map { result -> result.version }.sorted() shouldBe (2L..THREAD_COUNT + 1L).toList()
        productVersion(productId) shouldBe THREAD_COUNT + 1L
        val events = productEvents(productId)
        events.map { event -> event["version"].asLong() } shouldBe (1L..THREAD_COUNT + 1L).toList()
        events.last()["data"]["price"].asLong() shouldBe priceOf(productId)
        changed.single { result -> result.version == THREAD_COUNT + 1L }.price shouldBe priceOf(productId)
    }

    @Test
    fun `expectedVersion이 현재 버전과 다르면 바꾸지 않고 사건도 남기지 않는다`() {
        val productId = product(10_000)

        shouldThrow<ProductVersionConflictException> {
            changeProductService(
                ChangeProductCommand(
                    productId = productId,
                    expectedVersion = 5,
                    price = 12_000,
                ),
            )
        }

        productVersion(productId) shouldBe 1
        priceOf(productId) shouldBe 10_000
        productEvents(productId).size shouldBe 1
        changeProductService(
            ChangeProductCommand(
                productId = productId,
                expectedVersion = 1,
                price = 12_000,
            ),
        ).version shouldBe 2
    }

    @Test
    fun `바뀐 값이 없으면 version을 올리지 않고 사건도 남기지 않는다`() {
        val productId = product(10_000)

        val unchanged = changeProductService(
            ChangeProductCommand(
                productId = productId,
                price = 10_000,
            ),
        )

        unchanged.version shouldBe 1
        productVersion(productId) shouldBe 1
        productEvents(productId).size shouldBe 1
    }

    @Test
    fun `재고 차감과 복구는 version을 올리지 않고 사건도 남기지 않는다`() {
        val productId = product(10_000, stock = 5)

        val orderId = orderOf(1, productId to 2)
        stock(productId) shouldBe 3
        productVersion(productId) shouldBe 1
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        orderStatus(orderId) shouldBe "EXPIRED"

        stock(productId) shouldBe 5
        productVersion(productId) shouldBe 1
        productEvents(productId).size shouldBe 1
    }

    @Test
    fun `삭제된 상품은 다시 바꿀 수 없다`() {
        val productId = product(10_000)
        changeProductService(
            ChangeProductCommand(
                productId = productId,
                status = ProductStatus.DELETED,
            ),
        )

        shouldThrow<ProductNotFoundException> {
            changeProductService(
                ChangeProductCommand(
                    productId = productId,
                    status = ProductStatus.ON_SALE,
                ),
            )
        }

        productVersion(productId) shouldBe 2
        productEvents(productId).last()["type"].asString() shouldBe "PRODUCT_DELETED"
    }

    @Test
    fun `없는 상품은 바꿀 수 없다`() {
        shouldThrow<ProductNotFoundException> {
            changeProductService(
                ChangeProductCommand(
                    productId = 987_654,
                    price = 1_000,
                ),
            )
        }
    }

    private fun priceOf(productId: Long): Long {
        return orderDatabase
            .sql("SELECT representative_amount FROM products WHERE id = ?")
            .param(productId)
            .query(Long::class.java)
            .single()
    }

    companion object {
        private const val THREAD_COUNT = 8
    }
}
