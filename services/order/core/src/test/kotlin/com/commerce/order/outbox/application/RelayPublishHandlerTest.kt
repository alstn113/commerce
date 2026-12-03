package com.commerce.order.outbox.application

import com.commerce.order.common.application.FakeMonotonicClock
import com.commerce.order.common.application.UnacknowledgedFuture
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.util.concurrent.CompletableFuture

class RelayPublishHandlerTest :
    DescribeSpec({
        val monotonicClock = FakeMonotonicClock()
        val relayPublishHandler = RelayPublishHandler(monotonicClock)
        val claimedIds = (1L..7L).toList()

        beforeTest {
            monotonicClock.reset()
        }

        describe("발행 기한") {
            it("publish 호출이 늦어 기한이 지나면 남은 사건은 보내지 않는다") {
                var publishCalls = 0

                val futures = relayPublishHandler.publishAll(
                    eventName = "event",
                    claimedEvents = claimedIds,
                    idOf = { id -> id },
                    publish = {
                        publishCalls += 1
                        if (publishCalls in 2..3) {
                            monotonicClock.advance(Duration.ofSeconds(3))
                        }
                        CompletableFuture.completedFuture(Unit)
                    },
                )

                publishCalls shouldBe 3
                futures.keys shouldBe setOf(1L, 2L, 3L)
            }

            it("브로커가 죽어 publish가 예외를 던지면 남은 사건은 보내지 않는다") {
                var publishCalls = 0

                val futures = relayPublishHandler.publishAll(
                    eventName = "event",
                    claimedEvents = claimedIds,
                    idOf = { id -> id },
                    publish = {
                        publishCalls += 1
                        check(publishCalls == 1) { "broker down" }
                        CompletableFuture.completedFuture(Unit)
                    },
                )

                publishCalls shouldBe 2
                futures.keys shouldBe setOf(1L)
            }
        }

        describe("ACK 기한") {
            it("ACK가 오지 않는 사건이 여럿이어도 배치 전체의 대기는 기한 안에 끝나고 모두 확인되지 않은 것으로 돌려준다") {
                val deadlineNanos = relayPublishHandler.ackDeadlineNanos()

                val acknowledged = claimedIds.map { id ->
                    relayPublishHandler.acknowledged(
                        eventName = "event",
                        id = id,
                        future = UnacknowledgedFuture(monotonicClock),
                        deadlineNanos = deadlineNanos,
                    )
                }

                acknowledged.none { result -> result } shouldBe true
                monotonicClock.elapsed() shouldBe Duration.ofSeconds(RelayPublishHandler.ACK_DEADLINE_SECONDS)
            }

            it("보내지 못해 future가 없는 사건과 ACK가 온 사건을 구분한다") {
                val deadlineNanos = relayPublishHandler.ackDeadlineNanos()

                relayPublishHandler.acknowledged("event", 1, null, deadlineNanos) shouldBe false
                relayPublishHandler.acknowledged(
                    eventName = "event",
                    id = 2,
                    future = CompletableFuture.completedFuture(Unit),
                    deadlineNanos = deadlineNanos,
                ) shouldBe true
            }
        }
    })
