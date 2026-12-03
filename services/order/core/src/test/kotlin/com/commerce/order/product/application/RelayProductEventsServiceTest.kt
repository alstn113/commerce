package com.commerce.order.product.application

import com.commerce.order.common.application.FakeMonotonicClock
import com.commerce.order.common.application.UnacknowledgedFuture
import com.commerce.order.outbox.application.RelayPolicy
import com.commerce.order.outbox.application.RelayPublishHandler
import com.commerce.order.product.application.dto.ClaimedProductEvent
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture

class RelayProductEventsServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-26T03:00:00Z")
        val relayPolicy = RelayPolicy(lease = Duration.ofSeconds(30))
        val productEventRepository = mockk<ProductEventRepository>(relaxed = true)
        val productEventPublisher = mockk<ProductEventPublisher>()
        val monotonicClock = FakeMonotonicClock()
        val relayProductEventsService = RelayProductEventsService(
            productEventRepository = productEventRepository,
            productEventPublisher = productEventPublisher,
            clock = Clock.fixed(now, ZoneOffset.UTC),
            relayPolicy = relayPolicy,
            relayPublishHandler = RelayPublishHandler(monotonicClock),
            transactionTemplate = TransactionTemplate(mockk<PlatformTransactionManager>(relaxed = true)),
        )
        val token = slot<String>()

        fun claim(count: Int) {
            every {
                productEventRepository.claim(
                    limit = RelayProductEventsService.BATCH_SIZE,
                    now = now,
                    leaseUntil = now.plus(relayPolicy.lease),
                    token = capture(token),
                )
            } returns (1..count).map { id ->
                ClaimedProductEvent(
                    id = id.toLong(),
                    productId = id * 10L,
                    version = 1,
                    payload = "{}",
                    attempts = 0,
                )
            }
        }

        beforeTest {
            clearAllMocks()
            monotonicClock.reset()
        }

        describe("발행 결과 기록") {
            it("ACK를 받은 사건만 완료로 기록하고 보내지 못했거나 ACK가 없는 사건은 재시도로 돌린다") {
                claim(3)
                var publishCalls = 0
                every { productEventPublisher.publish(any(), any()) } answers {
                    publishCalls += 1
                    when (publishCalls) {
                        1 -> CompletableFuture.completedFuture(Unit)
                        2 -> UnacknowledgedFuture(monotonicClock)
                        else -> error("broker down")
                    }
                }

                relayProductEventsService() shouldBe 3

                verify(exactly = 1) { productEventRepository.markPublished(listOf(1L), token.captured) }
                verify { productEventRepository.retry(2, token.captured, now.plusSeconds(1)) }
                verify { productEventRepository.retry(3, token.captured, now.plusSeconds(1)) }
                monotonicClock.elapsed() shouldBeLessThan relayPolicy.lease
            }

            it("ACK가 없는 사건이 많아도 한 배치의 기다림은 기한 하나로 묶여 임대 시간을 넘지 않는다") {
                claim(7)
                every { productEventPublisher.publish(any(), any()) } answers { UnacknowledgedFuture(monotonicClock) }

                relayProductEventsService() shouldBe 7

                monotonicClock.elapsed() shouldBeLessThan relayPolicy.lease
            }
        }
    })
