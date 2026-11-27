package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.application.dto.IndexProductEventsCommand
import com.daon.commerce.catalog.indexing.application.exception.IndexUnavailableException
import com.daon.commerce.catalog.indexing.application.port.ProductEventDeadLetterPort
import com.daon.commerce.catalog.indexing.application.port.ProductIndexPort
import com.daon.commerce.catalog.indexing.domain.ProductDocument
import com.daon.commerce.catalog.indexing.domain.ProductEventOrigin
import com.daon.commerce.catalog.indexing.domain.ProductEventRecord
import com.daon.commerce.catalog.indexing.domain.ProductIndexOutcome
import com.daon.commerce.catalog.indexing.domain.RejectedProductEvent
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Instant

class IndexProductEventsServiceTest :
    DescribeSpec({
        fun eventOf(
            productId: Long,
            version: Long,
            offset: Long = version,
        ): ProductEventRecord {
            return ProductEventRecord(
                document = ProductDocument(
                    productId = productId,
                    version = version,
                    name = "상품 $productId",
                    category = "cat-001",
                    price = 1_000L * version,
                    status = "ON_SALE",
                    occurredAt = Instant.parse("2026-11-27T01:02:03Z"),
                ),
                origin = ProductEventOrigin(
                    topic = "product-events",
                    partition = 0,
                    offset = offset,
                    key = productId.toString(),
                    value = "{}",
                    signature = "signature",
                ),
            )
        }

        describe("상품 사건 색인") {
            it("한 배치 안의 같은 상품은 가장 높은 version 하나만 색인한다") {
                val productIndexPort = mockk<ProductIndexPort>(relaxed = true)
                val deadLetterPort = mockk<ProductEventDeadLetterPort>(relaxed = true)
                val documents = slot<List<ProductDocument>>()
                every { productIndexPort.liveIndexName() } returns "products-v1"
                every { productIndexPort.index(capture(documents)) } returns
                    ProductIndexOutcome(indexed = 2, stale = 0, rejectedProductIds = emptyList())
                val service = IndexProductEventsService(productIndexPort, deadLetterPort)

                val result = service(
                    IndexProductEventsCommand(
                        events = listOf(eventOf(1, 1), eventOf(2, 5), eventOf(1, 3), eventOf(1, 2)),
                        rejected = emptyList(),
                    ),
                )

                documents.captured.associate { document -> document.productId to document.version } shouldBe
                    mapOf(1L to 3L, 2L to 5L)
                result.received shouldBe 4
                result.coalesced shouldBe 2
                result.indexed shouldBe 2
            }

            it("인덱스가 거절한 문서의 사건과 받기 전에 거절된 사건은 DLT로 보낸다") {
                val productIndexPort = mockk<ProductIndexPort>(relaxed = true)
                val deadLetterPort = mockk<ProductEventDeadLetterPort>(relaxed = true)
                every { productIndexPort.liveIndexName() } returns "products-v1"
                every { productIndexPort.index(any()) } returns
                    ProductIndexOutcome(indexed = 1, stale = 0, rejectedProductIds = listOf(2))
                val poisoned = eventOf(2, 4)
                val unreadable = RejectedProductEvent(origin = eventOf(9, 1).origin, reason = "unreadable")
                val service = IndexProductEventsService(productIndexPort, deadLetterPort)

                val result = service(
                    IndexProductEventsCommand(events = listOf(eventOf(1, 1), poisoned), rejected = listOf(unreadable)),
                )

                result.deadLettered shouldBe 2
                verify(exactly = 1) { deadLetterPort.publish(unreadable) }
                verify(exactly = 1) {
                    deadLetterPort.publish(
                        RejectedProductEvent(
                            origin = poisoned.origin,
                            reason = IndexProductEventsService.REJECTED_BY_INDEX,
                        ),
                    )
                }
            }

            it("받기 전에 거절된 사건만 있는 배치는 인덱스를 부르지 않는다") {
                val productIndexPort = mockk<ProductIndexPort>(relaxed = true)
                val deadLetterPort = mockk<ProductEventDeadLetterPort>(relaxed = true)
                val service = IndexProductEventsService(productIndexPort, deadLetterPort)

                service(
                    IndexProductEventsCommand(
                        events = emptyList(),
                        rejected = listOf(RejectedProductEvent(origin = eventOf(9, 1).origin, reason = "wrong")),
                    ),
                )

                verify(exactly = 0) { productIndexPort.liveIndexName() }
                verify(exactly = 0) { productIndexPort.index(any()) }
                verify(exactly = 1) { deadLetterPort.publish(any()) }
            }

            it("라이브 인덱스가 없으면 인덱스를 만들지 않고 재시도하도록 실패하며 아무것도 보내지 않는다") {
                val productIndexPort = mockk<ProductIndexPort>(relaxed = true)
                val deadLetterPort = mockk<ProductEventDeadLetterPort>(relaxed = true)
                every { productIndexPort.liveIndexName() } returns null
                val service = IndexProductEventsService(productIndexPort, deadLetterPort)

                shouldThrow<IndexUnavailableException> {
                    service(
                        IndexProductEventsCommand(
                            events = listOf(eventOf(1, 1)),
                            rejected = listOf(RejectedProductEvent(origin = eventOf(9, 1).origin, reason = "wrong")),
                        ),
                    )
                }

                verify(exactly = 0) { productIndexPort.index(any()) }
                verify(exactly = 0) { productIndexPort.createBuildingIndex() }
                verify(exactly = 0) { deadLetterPort.publish(any()) }
            }
        }
    })
