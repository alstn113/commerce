package com.commerce.order.outbox.application

import com.commerce.order.common.application.FakeMonotonicClock
import com.commerce.order.common.application.UnacknowledgedFuture
import com.commerce.order.outbox.application.dto.ClaimedOrderEvent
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

class RelayOrderEventsServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-26T03:00:00Z")
        val relayPolicy = RelayPolicy(lease = Duration.ofSeconds(30))
        val orderEventRepository = mockk<OrderEventRepository>(relaxed = true)
        val eventPublisher = mockk<EventPublisher>()
        val monotonicClock = FakeMonotonicClock()
        val relayOrderEventsService = RelayOrderEventsService(
            orderEventRepository = orderEventRepository,
            eventPublisher = eventPublisher,
            clock = Clock.fixed(now, ZoneOffset.UTC),
            relayPolicy = relayPolicy,
            relayPublishHandler = RelayPublishHandler(monotonicClock),
            transactionTemplate = TransactionTemplate(mockk<PlatformTransactionManager>(relaxed = true)),
        )
        val token = slot<String>()

        fun claim(count: Int) {
            every {
                orderEventRepository.claim(
                    limit = RelayOrderEventsService.BATCH_SIZE,
                    now = now,
                    leaseUntil = now.plus(relayPolicy.lease),
                    token = capture(token),
                )
            } returns (1..count).map { id ->
                ClaimedOrderEvent(
                    id = id.toLong(),
                    orderId = id * 10L,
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
                every { eventPublisher.publish(any(), any()) } answers {
                    publishCalls += 1
                    when (publishCalls) {
                        1 -> CompletableFuture.completedFuture(Unit)
                        2 -> UnacknowledgedFuture(monotonicClock)
                        else -> error("broker down")
                    }
                }

                relayOrderEventsService() shouldBe 3

                verify(exactly = 1) { orderEventRepository.markPublished(any(), any()) }
                verify { orderEventRepository.markPublished(1, token.captured) }
                verify { orderEventRepository.retry(2, token.captured, now.plusSeconds(1)) }
                verify { orderEventRepository.retry(3, token.captured, now.plusSeconds(1)) }
                monotonicClock.elapsed() shouldBeLessThan relayPolicy.lease
            }

            it("ACK가 없는 사건이 많아도 한 배치의 기다림은 기한 하나로 묶여 임대 시간을 넘지 않는다") {
                claim(7)
                every { eventPublisher.publish(any(), any()) } answers { UnacknowledgedFuture(monotonicClock) }

                relayOrderEventsService() shouldBe 7

                monotonicClock.elapsed() shouldBeLessThan relayPolicy.lease
            }
        }
    })
