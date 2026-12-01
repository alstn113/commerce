package com.commerce.order.product.application

import com.commerce.order.common.application.FakeMonotonicClock
import com.commerce.order.common.application.UnacknowledgedFuture
import com.commerce.order.outbox.application.RelayPolicy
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
            monotonicClock = monotonicClock,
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

        describe("발행 기한") {
            it("publish 호출이 늦어 기한이 지나면 남은 사건은 보내지 않고 이미 보낸 사건만 완료로 기록한다") {
                claim(7)
                var publishCalls = 0
                every { productEventPublisher.publish(any(), any()) } answers {
                    publishCalls += 1
                    if (publishCalls in 2..3) {
                        monotonicClock.advance(Duration.ofSeconds(3))
                    }
                    CompletableFuture.completedFuture(Unit)
                }

                relayProductEventsService() shouldBe 7

                publishCalls shouldBe 3
                verify(exactly = 1) { productEventRepository.markPublished(listOf(1L, 2L, 3L), token.captured) }
                (4L..7L).forEach { id ->
                    verify { productEventRepository.retry(id, token.captured, now.plusSeconds(1)) }
                }
                monotonicClock.elapsed() shouldBeLessThan relayPolicy.lease
            }

            it("브로커가 죽어 publish가 예외를 던지면 남은 사건은 보내지 않고 이미 보낸 사건만 완료로 기록한다") {
                claim(3)
                var publishCalls = 0
                every { productEventPublisher.publish(any(), any()) } answers {
                    publishCalls += 1
                    check(publishCalls == 1) { "broker down" }
                    CompletableFuture.completedFuture(Unit)
                }

                relayProductEventsService() shouldBe 3

                publishCalls shouldBe 2
                verify(exactly = 1) { productEventRepository.markPublished(listOf(1L), token.captured) }
                verify { productEventRepository.retry(2, token.captured, now.plusSeconds(1)) }
                verify { productEventRepository.retry(3, token.captured, now.plusSeconds(1)) }
            }
        }

        describe("ACK 기한") {
            it("ACK가 오지 않는 사건이 여럿이어도 배치 전체의 대기는 임대보다 짧게 끝나고 모두 재시도로 돌아간다") {
                claim(7)
                every { productEventPublisher.publish(any(), any()) } answers { UnacknowledgedFuture(monotonicClock) }

                relayProductEventsService() shouldBe 7

                verify(exactly = 0) { productEventRepository.markPublished(any(), any()) }
                (1L..7L).forEach { id ->
                    verify { productEventRepository.retry(id, token.captured, now.plusSeconds(1)) }
                }
                monotonicClock.elapsed() shouldBeLessThan relayPolicy.lease
            }
        }
    })
