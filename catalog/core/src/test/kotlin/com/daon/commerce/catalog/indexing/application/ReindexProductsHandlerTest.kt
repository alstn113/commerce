package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.application.exception.ConsumerStopTimeoutException
import com.daon.commerce.catalog.indexing.application.exception.IndexUnavailableException
import com.daon.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
import com.daon.commerce.catalog.indexing.application.exception.ReindexFailedException
import com.daon.commerce.catalog.indexing.application.port.ProductEventConsumerPort
import com.daon.commerce.catalog.indexing.application.port.ProductIndexPort
import com.daon.commerce.catalog.indexing.application.port.ProductScanPort
import com.daon.commerce.catalog.indexing.domain.BuildingIndex
import com.daon.commerce.catalog.indexing.domain.ProductDocument
import com.daon.commerce.catalog.indexing.domain.ProductIndexOutcome
import com.daon.commerce.catalog.indexing.domain.ProductScanPage
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class ReindexProductsHandlerTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-28T03:00:00Z")
        val policy = IndexingPolicy(
            scanPageSize = 2,
            retainedOldIndexes = 1,
            staleBuildingAfter = Duration.ofHours(1),
        )

        fun document(productId: Long): ProductDocument {
            return ProductDocument(
                productId = productId,
                version = 3,
                name = "상품 $productId",
                category = "cat-001",
                price = 1_000,
                status = "ON_SALE",
                occurredAt = now,
            )
        }

        class Fixture {
            val productIndexPort = mockk<ProductIndexPort>(relaxed = true)
            val productScanPort = mockk<ProductScanPort>()
            val productEventConsumerPort = mockk<ProductEventConsumerPort>(relaxed = true)
            val handler = ReindexProductsHandler(
                productIndexPort = productIndexPort,
                productScanPort = productScanPort,
                productEventConsumerPort = productEventConsumerPort,
                indexingPolicy = policy,
                clock = Clock.fixed(now, ZoneOffset.UTC),
            )

            init {
                every { productIndexPort.buildingIndexes() } returns emptyList()
                every { productIndexPort.createBuildingIndex() } returns "products-v4"
                every { productScanPort.scan(0, 2) } returns
                    ProductScanPage(documents = listOf(document(1), document(2)), nextAfterId = null)
                every { productIndexPort.indexInto("products-v4", any()) } returns
                    ProductIndexOutcome(indexed = 2, stale = 0, rejectedProductIds = emptyList())
                every { productIndexPort.documentCount("products-v4") } returns 2
                every { productIndexPort.swapLiveIndex("products-v4") } returns "products-v3"
            }
        }

        describe("전체 재색인") {
            it("한 시간 넘게 남아 있는 만드는 중 인덱스는 지우고 재색인을 진행한다") {
                val fixture = Fixture()
                every { fixture.productIndexPort.buildingIndexes() } returns
                    listOf(BuildingIndex(name = "products-v3", startedAt = now.minus(Duration.ofHours(2))))

                val result = fixture.handler.reindex()

                result.indexName shouldBe "products-v4"
                result.previousIndexName shouldBe "products-v3"
                result.scanned shouldBe 2
                verify(exactly = 1) { fixture.productIndexPort.deleteIndex("products-v3") }
                verify(exactly = 1) { fixture.productEventConsumerPort.pause() }
                verify(exactly = 1) { fixture.productEventConsumerPort.resume() }
                verify(exactly = 1) { fixture.productIndexPort.deleteOutdatedIndexes(1) }
            }

            it("한 시간 안에 시작한 만드는 중 인덱스가 있으면 소비를 멈추지 않고 거절한다") {
                val fixture = Fixture()
                every { fixture.productIndexPort.buildingIndexes() } returns
                    listOf(BuildingIndex(name = "products-v3", startedAt = now.minus(Duration.ofMinutes(5))))

                shouldThrow<ReindexAlreadyRunningException> { fixture.handler.reindex() }

                verify(exactly = 0) { fixture.productEventConsumerPort.pause() }
                verify(exactly = 0) { fixture.productIndexPort.createBuildingIndex() }
                verify(exactly = 0) { fixture.productIndexPort.deleteIndex(any()) }
            }

            it("건수 대사가 어긋나면 별칭을 바꾸지 않고 새 인덱스를 지우고 소비를 재개한다") {
                val fixture = Fixture()
                every { fixture.productIndexPort.documentCount("products-v4") } returns 1
                every { fixture.productIndexPort.liveIndexName() } returns "products-v3"

                shouldThrow<ReindexFailedException> { fixture.handler.reindex() }

                verify(exactly = 0) { fixture.productIndexPort.swapLiveIndex(any()) }
                verify(exactly = 1) { fixture.productIndexPort.deleteIndex("products-v4") }
                verify(exactly = 1) { fixture.productEventConsumerPort.resume() }
            }

            it("소비를 멈추는 데 시간이 초과되면 스캔도 새 인덱스 생성도 하지 않고 소비를 재개한다") {
                val fixture = Fixture()
                every { fixture.productEventConsumerPort.pause() } throws ConsumerStopTimeoutException("still running")

                shouldThrow<ConsumerStopTimeoutException> { fixture.handler.reindex() }

                verify(exactly = 0) { fixture.productIndexPort.createBuildingIndex() }
                verify(exactly = 0) { fixture.productScanPort.scan(any(), any()) }
                verify(exactly = 0) { fixture.productIndexPort.swapLiveIndex(any()) }
                verify(exactly = 1) { fixture.productEventConsumerPort.resume() }
            }

            it("소비를 멈추다 예외가 나도 소비를 재개하고 같은 예외를 던진다") {
                val fixture = Fixture()
                every { fixture.productEventConsumerPort.pause() } throws IllegalStateException("broker lost")

                shouldThrow<IllegalStateException> { fixture.handler.reindex() }

                verify(exactly = 0) { fixture.productScanPort.scan(any(), any()) }
                verify(exactly = 1) { fixture.productEventConsumerPort.resume() }
            }

            it("멈추기 시작한 뒤에야 스캔하고 별칭 교체 전에 소비 재개는 하지 않는다") {
                val fixture = Fixture()

                fixture.handler.reindex()

                verifyOrder {
                    fixture.productEventConsumerPort.pause()
                    fixture.productScanPort.scan(0, 2)
                    fixture.productIndexPort.swapLiveIndex("products-v4")
                    fixture.productEventConsumerPort.resume()
                }
            }

            it("색인이 거절한 상품이 하나라도 있으면 별칭을 바꾸지 않고 새 인덱스를 지우고 소비를 재개한다") {
                val fixture = Fixture()
                every { fixture.productIndexPort.indexInto("products-v4", any()) } returns
                    ProductIndexOutcome(indexed = 1, stale = 0, rejectedProductIds = listOf(2))
                every { fixture.productIndexPort.liveIndexName() } returns "products-v3"

                shouldThrow<ReindexFailedException> { fixture.handler.reindex() }

                verify(exactly = 0) { fixture.productIndexPort.refresh(any()) }
                verify(exactly = 0) { fixture.productIndexPort.swapLiveIndex(any()) }
                verify(exactly = 1) { fixture.productIndexPort.deleteIndex("products-v4") }
                verify(exactly = 1) { fixture.productEventConsumerPort.resume() }
            }

            it("거절이 나온 쪽 이후의 페이지는 스캔하지 않는다") {
                val fixture = Fixture()
                every { fixture.productScanPort.scan(0, 2) } returns
                    ProductScanPage(documents = listOf(document(1), document(2)), nextAfterId = 2)
                every { fixture.productIndexPort.indexInto("products-v4", any()) } returns
                    ProductIndexOutcome(indexed = 1, stale = 0, rejectedProductIds = listOf(2))
                every { fixture.productIndexPort.liveIndexName() } returns null

                shouldThrow<ReindexFailedException> { fixture.handler.reindex() }

                verify(exactly = 0) { fixture.productScanPort.scan(2, 2) }
            }

            it("교체 요청이 실패했어도 별칭이 이미 새 인덱스를 가리키면 새 인덱스를 지우지 않는다") {
                val fixture = Fixture()
                every { fixture.productIndexPort.swapLiveIndex("products-v4") } throws
                    IndexUnavailableException("timed out after the swap")
                every { fixture.productIndexPort.liveIndexName() } returns "products-v4"

                shouldThrow<IndexUnavailableException> { fixture.handler.reindex() }

                verify(exactly = 0) { fixture.productIndexPort.deleteIndex("products-v4") }
                verify(exactly = 1) { fixture.productEventConsumerPort.resume() }
            }

            it("교체 요청이 실패하고 별칭이 옛 인덱스에 남아 있으면 새 인덱스를 지운다") {
                val fixture = Fixture()
                every { fixture.productIndexPort.swapLiveIndex("products-v4") } throws
                    IndexUnavailableException("refused")
                every { fixture.productIndexPort.liveIndexName() } returns "products-v3"

                shouldThrow<IndexUnavailableException> { fixture.handler.reindex() }

                verify(exactly = 1) { fixture.productIndexPort.deleteIndex("products-v4") }
            }
        }
    })
