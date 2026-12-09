package com.commerce.order.product.application

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cart.application.dto.AddCartItemCommand
import com.commerce.order.product.application.dto.AddSkuCommand
import com.commerce.order.product.application.dto.ChangeProductCommand
import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.application.dto.CreateProductCommand
import com.commerce.order.product.application.dto.DeleteProductCommand
import com.commerce.order.product.application.dto.DeleteSkuCommand
import com.commerce.order.product.application.dto.NewSku
import com.commerce.order.product.application.exception.InvalidSkuOptionsException
import com.commerce.order.product.application.exception.InvalidSkuStatusException
import com.commerce.order.product.application.exception.LastSkuRequiredException
import com.commerce.order.product.application.exception.ProductNotFoundException
import com.commerce.order.product.application.exception.ProductVersionConflictException
import com.commerce.order.product.application.exception.SkuLimitExceededException
import com.commerce.order.product.application.exception.SkuNotFoundException
import com.commerce.order.product.application.exception.SkuOptionConflictException
import com.commerce.order.product.domain.ProductStatus
import com.commerce.order.product.domain.Sku
import com.commerce.order.product.domain.SkuStatus
import com.commerce.support.concurrently
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ManageSkuIT : OrderIntegrationTest() {
    private fun redAndBlue(): Triple<Long, Long, Long> {
        val created = productWithSkus(
            listOf(
                NewSku(price = 10_000, availableQuantity = 5, firstOptionValue = "빨강", secondOptionValue = "M"),
                NewSku(price = 12_000, availableQuantity = 7, firstOptionValue = "파랑", secondOptionValue = "M"),
            ),
        )
        return Triple(created.productId, created.skuIds[0], created.skuIds[1])
    }

    private fun skuRows(productId: Long): List<Triple<Long, String, String>> {
        return orderDatabase
            .sql("SELECT id, status, product_status FROM skus WHERE product_id = ? ORDER BY id")
            .param(productId)
            .query { resultSet, _ -> Triple(resultSet.getLong(1), resultSet.getString(2), resultSet.getString(3)) }
            .list()
    }

    private fun representativeAmount(productId: Long): Long {
        return orderDatabase
            .sql("SELECT representative_amount FROM products WHERE id = ?")
            .param(productId)
            .query(Long::class.java)
            .single()
    }

    private fun insertDeletedSkus(productId: Long, count: Int) {
        (1..count).chunked(50).forEach { chunk ->
            val values = chunk.joinToString(",") { index ->
                "($productId, '삭제$index', '', 1000, 0, 'DELETED', 'ON_SALE')"
            }
            orderDatabase
                .sql(
                    """
                    INSERT INTO skus (product_id, first_option_value, second_option_value, price_amount, available_quantity,
                        status, product_status)
                    VALUES $values
                    """.trimIndent(),
                ).update()
        }
    }

    @Test
    fun `옵션 상품을 만들면 대표가는 최저가이고 사건에 옵션 축 이름과 SKU 목록이 실린다`() {
        val (productId, redMedium, blueMedium) = redAndBlue()

        representativeAmount(productId) shouldBe 10_000
        availableQuantity(productId) shouldBe 12
        val event = productEvents(productId).single()
        event["type"].asString() shouldBe "PRODUCT_CREATED"
        event["data"]["price"].asLong() shouldBe 10_000
        event["data"]["optionNames"].values().map { name -> name.asString() } shouldBe listOf("색상", "사이즈")
        event["data"]["skus"].values().map { sku -> sku["skuId"].asLong() } shouldBe listOf(redMedium, blueMedium)
        event["data"]["skus"].values().map { sku -> sku["firstOptionValue"].asString() } shouldBe listOf("빨강", "파랑")
    }

    @Test
    fun `옵션 축 수와 옵션 값이 맞지 않으면 만들 수 없다`() {
        listOf(
            CreateProductCommand(
                name = "a",
                skus = listOf(NewSku(price = 1_000, availableQuantity = 1, firstOptionValue = "빨강")),
            ),
            CreateProductCommand(
                name = "a",
                optionNames = listOf("색상"),
                skus = listOf(NewSku(price = 1_000, availableQuantity = 1)),
            ),
            CreateProductCommand(
                name = "a",
                optionNames = listOf("색상"),
                skus = listOf(
                    NewSku(price = 1_000, availableQuantity = 1, firstOptionValue = "빨강", secondOptionValue = "M"),
                ),
            ),
            CreateProductCommand(
                name = "a",
                optionNames = listOf("색상", "사이즈"),
                skus = listOf(
                    NewSku(price = 1_000, availableQuantity = 1, firstOptionValue = "빨강", secondOptionValue = " "),
                ),
            ),
            CreateProductCommand(
                name = "a",
                optionNames = listOf("색", "크", "무"),
                skus = listOf(NewSku(price = 1_000, availableQuantity = 1, firstOptionValue = "빨강")),
            ),
        ).forEach { command ->
            shouldThrow<InvalidSkuOptionsException> { createProductService(command) }
        }

        orderDatabase.sql("SELECT COUNT(*) FROM products").query(Int::class.java).single() shouldBe 0
    }

    @Test
    fun `같은 옵션 조합은 요청 안에서도 대소문자만 달라도 충돌하고 상품은 만들어지지 않는다`() {
        shouldThrow<SkuOptionConflictException> {
            productWithSkus(
                listOf(
                    NewSku(price = 1_000, availableQuantity = 1, firstOptionValue = "빨강", secondOptionValue = "M"),
                    NewSku(price = 1_000, availableQuantity = 1, firstOptionValue = " 빨강 ", secondOptionValue = "m"),
                ),
            )
        }

        orderDatabase.sql("SELECT COUNT(*) FROM products").query(Int::class.java).single() shouldBe 0
        orderDatabase.sql("SELECT COUNT(*) FROM skus").query(Int::class.java).single() shouldBe 0
    }

    @Test
    fun `SKU를 더하면 version이 오르고 사건이 한 건 남으며 새 SKU는 상품의 현재 상태를 복제한다`() {
        val (productId, _, _) = redAndBlue()
        changeProductService(ChangeProductCommand(productId = productId, status = ProductStatus.SUSPENDED))

        val added = addSkuService(
            AddSkuCommand(
                productId = productId,
                price = 8_000,
                availableQuantity = 3,
                firstOptionValue = "초록",
                secondOptionValue = "S",
            ),
        )

        added.version shouldBe 3
        productVersion(productId) shouldBe 3
        skuRows(productId).map { row -> row.third }.distinct() shouldBe listOf("SUSPENDED")
        skuRows(productId).last().first shouldBe added.skuId
        representativeAmount(productId) shouldBe 8_000
        productEvents(productId).map { event -> event["version"].asLong() } shouldBe listOf(1L, 2L, 3L)
        productEvents(productId).last()["data"]["skus"].size() shouldBe 3
    }

    @Test
    fun `이미 있는 조합은 삭제된 SKU와도 충돌하고 옵션 축에 맞지 않는 값은 거절한다`() {
        val (productId, redMedium, _) = redAndBlue()
        deleteSkuService(DeleteSkuCommand(productId = productId, skuId = redMedium))

        shouldThrow<SkuOptionConflictException> {
            addSkuService(
                AddSkuCommand(
                    productId = productId,
                    price = 1_000,
                    availableQuantity = 1,
                    firstOptionValue = "빨강",
                    secondOptionValue = "M",
                ),
            )
        }
        shouldThrow<InvalidSkuOptionsException> {
            addSkuService(
                AddSkuCommand(productId = productId, price = 1_000, availableQuantity = 1, firstOptionValue = "초록"),
            )
        }
        productVersion(productId) shouldBe 2
    }

    @Test
    fun `마지막 살아 있는 SKU는 판매중이 아니어도 지울 수 없고 이미 삭제한 SKU를 다시 지워도 그대로다`() {
        val (productId, redMedium, blueMedium) = redAndBlue()
        changeSkuService(ChangeSkuCommand(productId = productId, skuId = blueMedium, status = SkuStatus.SUSPENDED))
        deleteSkuService(DeleteSkuCommand(productId = productId, skuId = redMedium))
        val versionBefore = productVersion(productId)

        shouldThrow<LastSkuRequiredException> {
            deleteSkuService(DeleteSkuCommand(productId = productId, skuId = blueMedium))
        }
        deleteSkuService(DeleteSkuCommand(productId = productId, skuId = redMedium))

        productVersion(productId) shouldBe versionBefore
        skuRows(productId).map { row -> row.second } shouldBe listOf("DELETED", "SUSPENDED")
    }

    @Test
    fun `다른 상품의 SKU는 바꾸거나 지울 수 없다`() {
        val (productId, _, _) = redAndBlue()
        val (_, otherSku, _) = redAndBlue()

        shouldThrow<SkuNotFoundException> {
            changeSkuService(ChangeSkuCommand(productId = productId, skuId = otherSku, price = 1_000))
        }
        shouldThrow<SkuNotFoundException> {
            deleteSkuService(DeleteSkuCommand(productId = productId, skuId = otherSku))
        }
    }

    @Test
    fun `삭제한 SKU는 중지로만 되살리고 되살림도 살아 있는 SKU 100개를 넘길 수 없다`() {
        val created = productWithSkus(
            skus = (1..Sku.MAX_ALIVE).map { index ->
                NewSku(
                    price = 1_000,
                    availableQuantity = 1,
                    firstOptionValue = "옵션$index",
                )
            },
            optionNames = listOf("옵션"),
        )
        val productId = created.productId
        val deleted = created.skuIds.first()
        deleteSkuService(DeleteSkuCommand(productId = productId, skuId = deleted))
        val replacement = addSkuService(
            AddSkuCommand(productId = productId, price = 1_000, availableQuantity = 1, firstOptionValue = "교체"),
        )

        shouldThrow<InvalidSkuStatusException> {
            changeSkuService(ChangeSkuCommand(productId = productId, skuId = deleted, status = SkuStatus.ON_SALE))
        }
        shouldThrow<InvalidSkuStatusException> {
            changeSkuService(ChangeSkuCommand(productId = productId, skuId = deleted, price = 2_000))
        }
        shouldThrow<SkuLimitExceededException> {
            changeSkuService(ChangeSkuCommand(productId = productId, skuId = deleted, status = SkuStatus.SUSPENDED))
        }
        skuRows(productId).count { row -> row.second != "DELETED" } shouldBe Sku.MAX_ALIVE
        deleteSkuService(DeleteSkuCommand(productId = productId, skuId = replacement.skuId))
        changeSkuService(ChangeSkuCommand(productId = productId, skuId = deleted, status = SkuStatus.SUSPENDED))
        skuRows(productId).count { row -> row.second != "DELETED" } shouldBe Sku.MAX_ALIVE
    }

    @Test
    fun `삭제를 포함해 SKU 행이 200개가 되면 더 만들 수 없다`() {
        val productId = product(1_000)
        insertDeletedSkus(productId = productId, count = Sku.MAX_TOTAL - 1)

        shouldThrow<SkuLimitExceededException> {
            addSkuService(AddSkuCommand(productId = productId, price = 1_000, availableQuantity = 1))
        }
    }

    @Test
    fun `상품 상태를 바꾸면 삭제된 SKU를 포함한 모든 SKU의 복제 상태가 같이 바뀌고 SKU 자체 상태는 그대로다`() {
        val (productId, redMedium, blueMedium) = redAndBlue()
        changeSkuService(ChangeSkuCommand(productId = productId, skuId = blueMedium, status = SkuStatus.SUSPENDED))
        deleteSkuService(DeleteSkuCommand(productId = productId, skuId = redMedium))

        changeProductService(ChangeProductCommand(productId = productId, status = ProductStatus.SUSPENDED))

        skuRows(productId).map { row -> row.second to row.third } shouldBe
            listOf("DELETED" to "SUSPENDED", "SUSPENDED" to "SUSPENDED")
        changeProductService(ChangeProductCommand(productId = productId, status = ProductStatus.ON_SALE))
        skuRows(productId).map { row -> row.third }.distinct() shouldBe listOf("ON_SALE")
        deleteProductService(DeleteProductCommand(productId = productId))
        skuRows(productId).map { row -> row.third }.distinct() shouldBe listOf("DELETED")
        orderDatabase
            .sql(
                "SELECT COUNT(*) FROM skus s JOIN products p ON p.id = s.product_id WHERE s.product_status <> p.status",
            ).query(Int::class.java)
            .single() shouldBe 0
    }

    @Test
    fun `대표가는 SKU 가격·상태·삭제에 따라 다시 계산되고 품절 SKU도 포함한다`() {
        val (productId, redMedium, blueMedium) = redAndBlue()
        representativeAmount(productId) shouldBe 10_000

        changeSkuService(ChangeSkuCommand(productId = productId, skuId = redMedium, price = 15_000))
        representativeAmount(productId) shouldBe 12_000
        changeSkuService(ChangeSkuCommand(productId = productId, skuId = redMedium, price = 9_000))
        representativeAmount(productId) shouldBe 9_000
        changeSkuService(ChangeSkuCommand(productId = productId, skuId = redMedium, status = SkuStatus.SUSPENDED))
        representativeAmount(productId) shouldBe 12_000
        changeSkuService(ChangeSkuCommand(productId = productId, skuId = blueMedium, status = SkuStatus.SUSPENDED))
        representativeAmount(productId) shouldBe 9_000
        changeSkuService(ChangeSkuCommand(productId = productId, skuId = blueMedium, status = SkuStatus.ON_SALE))
        deleteSkuService(DeleteSkuCommand(productId = productId, skuId = redMedium))
        representativeAmount(productId) shouldBe 12_000
    }

    @Test
    fun `대표가가 그대로여도 SKU가 실제로 바뀌면 version이 오르고 사건이 한 건 남고 바뀐 것이 없으면 아무것도 안 남는다`() {
        val (productId, _, blueMedium) = redAndBlue()
        productVersion(productId) shouldBe 1

        changeSkuService(ChangeSkuCommand(productId = productId, skuId = blueMedium, price = 13_000))
        productVersion(productId) shouldBe 2
        representativeAmount(productId) shouldBe 10_000
        productEvents(productId).last()["data"]["skus"][1]["price"].asLong() shouldBe 13_000

        changeSkuService(ChangeSkuCommand(productId = productId, skuId = blueMedium, price = 13_000))
        changeSkuService(ChangeSkuCommand(productId = productId, skuId = blueMedium))
        productVersion(productId) shouldBe 2
        productEvents(productId).size shouldBe 2
    }

    @Test
    fun `SKU만 바꿔도 expectedVersion을 비교하고 같은 expectedVersion의 동시 요청은 하나만 성공한다`() {
        val (productId, redMedium, blueMedium) = redAndBlue()

        shouldThrow<ProductVersionConflictException> {
            changeSkuService(
                ChangeSkuCommand(productId = productId, skuId = redMedium, expectedVersion = 9, price = 1_000),
            )
        }
        val results = concurrently(2) { index ->
            runCatching {
                changeSkuService(
                    ChangeSkuCommand(
                        productId = productId,
                        skuId = if (index == 0) redMedium else blueMedium,
                        expectedVersion = 1,
                        price = 20_000L + index,
                    ),
                )
            }
        }

        results.count { result -> result.isSuccess } shouldBe 1
        results.single { result -> result.isFailure }.exceptionOrNull()!!.javaClass shouldBe
            ProductVersionConflictException::class.java
        productVersion(productId) shouldBe 2
        productEvents(productId).size shouldBe 2
    }

    @Test
    fun `삭제된 상품의 SKU는 바꿀 수도 더할 수도 없다`() {
        val (productId, redMedium, _) = redAndBlue()
        deleteProductService(DeleteProductCommand(productId = productId))

        shouldThrow<ProductNotFoundException> {
            changeSkuService(ChangeSkuCommand(productId = productId, skuId = redMedium, price = 1_000))
        }
        shouldThrow<ProductNotFoundException> {
            addSkuService(
                AddSkuCommand(productId = productId, price = 1_000, availableQuantity = 1, firstOptionValue = "초록"),
            )
        }
        shouldThrow<ProductNotFoundException> {
            deleteSkuService(DeleteSkuCommand(productId = productId, skuId = redMedium))
        }
    }

    @Test
    fun `주문과 취소로 재고가 바뀌어도 상품 version과 사건은 그대로다`() {
        val (productId, redMedium, _) = redAndBlue()
        addCartItemService(
            AddCartItemCommand(userId = 1, skuId = redMedium, quantity = 2),
        )
        placeWholeCart(1)

        skuStock(redMedium) shouldBe 3
        productVersion(productId) shouldBe 1
        productEvents(productId).size shouldBe 1
    }
}
