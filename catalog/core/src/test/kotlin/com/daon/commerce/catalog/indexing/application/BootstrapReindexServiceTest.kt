package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.domain.ProductDocument
import com.daon.commerce.catalog.indexing.domain.ProductIndexOutcome
import com.daon.commerce.catalog.indexing.domain.ProductScanPage
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class BootstrapReindexServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-28T03:00:00Z")

        class Fixture {
            val productIndex = mockk<ProductIndex>(relaxed = true)
            val productScanner = mockk<ProductScanner>()
            val service = BootstrapReindexService(
                productIndex = productIndex,
                reindexProductsHandler = ReindexProductsHandler(
                    productIndex = productIndex,
                    productScanner = productScanner,
                    productEventConsumerControl = mockk<ProductEventConsumerControl>(relaxed = true),
                    indexingPolicy = IndexingPolicy(
                        scanPageSize = 2,
                        retainedOldIndexes = 1,
                        staleBuildingAfter = Duration.ofHours(1),
                    ),
                    clock = Clock.fixed(now, ZoneOffset.UTC),
                ),
            )

            init {
                every { productIndex.buildingIndexes() } returns emptyList()
                every { productIndex.createBuildingIndex() } returns "products-v1"
                every { productScanner.scan(0, 2) } returns
                    ProductScanPage(
                        documents = listOf(
                            ProductDocument(
                                productId = 1,
                                version = 1,
                                name = "상품 1",
                                category = "cat-001",
                                price = 1_000,
                                status = "ON_SALE",
                                occurredAt = now,
                            ),
                        ),
                        nextAfterId = null,
                    )
                every { productIndex.indexInto("products-v1", any()) } returns
                    ProductIndexOutcome(indexed = 1, stale = 0, rejectedProductIds = emptyList())
                every { productIndex.documentCount("products-v1") } returns 1
                every { productIndex.swapLiveIndex("products-v1") } returns null
            }
        }

        describe("부트스트랩 재색인") {
            it("라이브 인덱스가 없으면 DB 전체를 재색인해 첫 인덱스를 만든다") {
                val fixture = Fixture()
                every { fixture.productIndex.liveIndexName() } returns null

                val result = fixture.service()

                result?.indexName shouldBe "products-v1"
                result?.scanned shouldBe 1
                verify(exactly = 1) { fixture.productIndex.swapLiveIndex("products-v1") }
            }

            it("라이브 인덱스가 이미 있으면 아무것도 하지 않는다") {
                val fixture = Fixture()
                every { fixture.productIndex.liveIndexName() } returns "products-v3"

                fixture.service().shouldBeNull()

                verify(exactly = 0) { fixture.productIndex.createBuildingIndex() }
                verify(exactly = 0) { fixture.productScanner.scan(any(), any()) }
            }
        }
    })
