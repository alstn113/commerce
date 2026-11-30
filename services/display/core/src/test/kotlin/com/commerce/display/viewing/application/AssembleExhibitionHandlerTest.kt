package com.commerce.display.viewing.application

import com.commerce.display.exhibition.application.exception.ExhibitionNotPublishableException
import com.commerce.display.exhibition.application.exception.ExhibitionProductsUnavailableException
import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.exhibition.domain.exhibitionOf
import com.commerce.display.exhibition.domain.sectionOf
import com.commerce.display.viewing.domain.AssemblyFailure
import com.commerce.display.viewing.domain.AssemblyOutcome
import com.commerce.display.viewing.domain.AssemblyTrigger
import com.commerce.display.viewing.domain.ViewingMetric
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.verify
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class AssembleExhibitionHandlerTest :
    DescribeSpec({
        fun harnessWith(productIds: List<Long>, queueCapacity: Int = 32): AssemblyHarness {
            val harness = AssemblyHarness(queueCapacity = queueCapacity)
            harness.exhibitionExists(exhibitionOf(listOf(sectionOf(productIds)), version = 7))
            productIds.forEach { productId -> harness.productCardReader.onSale(productId) }
            return harness
        }

        describe("조립") {
            it("상품이 100개를 넘으면 100개씩 순차로 부르고 관측 시각은 첫 호출 시작이다") {
                val harness = harnessWith((1L..101L).toList())
                val startedAt = harness.clock.instant()

                val outcome = harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)

                outcome.shouldBeInstanceOf<AssemblyOutcome.Ready>()
                harness.productCardReader.calls.map { call -> call.size } shouldBe listOf(100, 1)
                outcome.snapshot.observedAt shouldBe startedAt
                outcome.snapshot.cardCount shouldBe 101
                harness.snapshotStore.local[1]?.version shouldBe 7
                harness.snapshotStore.shared[1]?.version shouldBe 7
            }

            it("청크 하나라도 실패하면 전체가 실패이고 부분 값은 저장하지 않는다") {
                val harness = harnessWith((1L..150L).toList())
                harness.productCardReader.failOnCall = 2

                val outcome = harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)

                outcome shouldBe AssemblyOutcome.Failed(AssemblyFailure.PRODUCTS_UNAVAILABLE)
                harness.snapshotStore.local.isEmpty() shouldBe true
                harness.snapshotStore.shared.isEmpty() shouldBe true
            }

            it("지면이 없거나 공개 중이 아니면 NotFound이고 상품 원본을 부르지 않는다") {
                val harness = harnessWith(listOf(1))
                every { harness.exhibitionRepository.find(2) } returns null
                every { harness.exhibitionRepository.find(3) } returns
                    exhibitionOf(listOf(sectionOf(listOf(1))), status = DisplayStatus.SUSPENDED).copy(id = 3)

                harness.handler.assembleAndWait(2, AssemblyTrigger.COLD, minVersion = 1) shouldBe
                    AssemblyOutcome.NotFound
                harness.handler.assembleAndWait(3, AssemblyTrigger.COLD, minVersion = 1) shouldBe
                    AssemblyOutcome.NotFound
                harness.productCardReader.calls.shouldBeEmpty()
            }

            it("같은 지면을 동시에 200번 요청해도 상품 원본 조회는 한 번이다") {
                val harness = harnessWith(listOf(1, 2, 3))
                harness.productCardReader.gate = CountDownLatch(1)
                harness.productCardReader.entered = CountDownLatch(1)
                val results = ConcurrentLinkedQueue<AssemblyOutcome>()
                val waiters = (1..WAITERS).map {
                    thread {
                        results += harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                    }
                }
                harness.productCardReader.entered?.await()
                harness.awaitUntil { waiters.all { waiter -> waiter.state == Thread.State.TIMED_WAITING } }
                harness.productCardReader.gate?.countDown()
                waiters.forEach { waiter -> waiter.join() }

                results.size shouldBe WAITERS
                results.all { outcome -> outcome is AssemblyOutcome.Ready } shouldBe true
                harness.productCardReader.calls.size shouldBe 1
            }

            it("저장소가 쓰기를 거절해도 조립한 값은 낸다") {
                val harness = harnessWith(listOf(1))
                harness.snapshotStore.sharedDown = true

                val outcome = harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)

                outcome.shouldBeInstanceOf<AssemblyOutcome.Ready>()
                harness.snapshotStore.local[1]?.version shouldBe 7
            }

            it("값이 너무 크면 조립 실패다") {
                val harness = harnessWith(listOf(1))
                harness.snapshotStore.tooLarge = true

                harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1) shouldBe
                    AssemblyOutcome.Failed(AssemblyFailure.TOO_LARGE)
            }
        }

        describe("Redis 채택") {
            it("버전이 최소 이상이고 soft 만료 전인 값은 상품 원본을 부르지 않고 채택한다") {
                val harness = harnessWith(listOf(1))
                val shared = harness.handler
                    .assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                    .shouldBeInstanceOf<AssemblyOutcome.Ready>()
                    .snapshot
                harness.snapshotStore.local.clear()
                harness.productCardReader.calls.clear()

                val outcome = harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 7)

                outcome shouldBe AssemblyOutcome.Ready(shared)
                harness.productCardReader.calls.shouldBeEmpty()
            }

            it("최소 버전보다 낮거나 soft 만료된 값은 채택하지 않고 새로 조립한다") {
                val harness = harnessWith(listOf(1))
                harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                harness.productCardReader.calls.clear()

                harness.handler.assembleAndWait(1, AssemblyTrigger.VERSION, minVersion = 8)
                harness.productCardReader.calls.size shouldBe 1

                harness.clock.advance(Duration.ofSeconds(31))
                harness.handler.assembleAndWait(1, AssemblyTrigger.SOFT, minVersion = 7)
                harness.productCardReader.calls.size shouldBe 2
            }

            it("Redis를 못 읽으면 미스로 보고 직접 조립한다") {
                val harness = harnessWith(listOf(1))
                harness.snapshotStore.sharedDown = true

                harness.handler
                    .assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                    .shouldBeInstanceOf<AssemblyOutcome.Ready>()
                harness.productCardReader.calls.size shouldBe 1
            }
        }

        describe("조립 줄과 원본 보호") {
            it("큐에서 기한이 지난 작업은 상품 원본을 부르지 않고 버린다") {
                val harness = harnessWith(listOf(1))
                every { harness.exhibitionRepository.find(2) } returns
                    exhibitionOf(listOf(sectionOf(listOf(1)))).copy(id = 2)
                harness.productCardReader.gate = CountDownLatch(1)
                harness.productCardReader.entered = CountDownLatch(1)
                val first = CompletableFuture.supplyAsync {
                    harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                }
                harness.productCardReader.entered?.await()
                val second = CompletableFuture.supplyAsync {
                    harness.handler.assembleAndWait(2, AssemblyTrigger.COLD, minVersion = 1)
                }
                harness.awaitUntil { harness.lane.queuedCount() == 1 }
                harness.monotonicClock.advance(Duration.ofMillis(1_600))
                harness.productCardReader.gate?.countDown()

                first.get().shouldBeInstanceOf<AssemblyOutcome.Ready>()
                second.get() shouldBe AssemblyOutcome.Failed(AssemblyFailure.EXPIRED)
                harness.productCardReader.calls.size shouldBe 1
                harness.statistics.countOf(ViewingMetric.ASSEMBLIES, "cold", "expired") shouldBe 1
            }

            it("큐에서 기한이 지나 버려진 작업은 워커를 쉬게 하지 않아 바로 뒤의 다른 지면은 정상 조립한다") {
                val harness = harnessWith(listOf(1))
                (2L..3L).forEach { id ->
                    every { harness.exhibitionRepository.find(id) } returns
                        exhibitionOf(listOf(sectionOf(listOf(1)))).copy(id = id)
                }
                harness.productCardReader.gate = CountDownLatch(1)
                harness.productCardReader.entered = CountDownLatch(1)
                val first = CompletableFuture.supplyAsync {
                    harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                }
                harness.productCardReader.entered?.await()
                val expired = CompletableFuture.supplyAsync {
                    harness.handler.assembleAndWait(2, AssemblyTrigger.COLD, minVersion = 1)
                }
                harness.awaitUntil { harness.lane.queuedCount() == 1 }
                harness.monotonicClock.advance(Duration.ofMillis(1_600))
                harness.productCardReader.gate?.countDown()
                first.get().shouldBeInstanceOf<AssemblyOutcome.Ready>()
                expired.get() shouldBe AssemblyOutcome.Failed(AssemblyFailure.EXPIRED)

                harness.handler
                    .assembleAndWait(3, AssemblyTrigger.COLD, minVersion = 1)
                    .shouldBeInstanceOf<AssemblyOutcome.Ready>()
                harness.productCardReader.calls.size shouldBe 2
            }

            it("실패하면 워커 전체가 2초, 그 지면이 5초 쉬고 그동안 상품 원본을 부르지 않는다") {
                val harness = harnessWith(listOf(1))
                every { harness.exhibitionRepository.find(2) } returns
                    exhibitionOf(listOf(sectionOf(listOf(1)))).copy(id = 2)
                harness.productCardReader.failOnCall = 1

                harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1) shouldBe
                    AssemblyOutcome.Failed(AssemblyFailure.PRODUCTS_UNAVAILABLE)
                harness.handler.assembleAndWait(2, AssemblyTrigger.COLD, minVersion = 1) shouldBe
                    AssemblyOutcome.Failed(AssemblyFailure.PAUSED)
                harness.productCardReader.calls.size shouldBe 1

                harness.monotonicClock.advance(Duration.ofMillis(2_100))
                harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1) shouldBe
                    AssemblyOutcome.Failed(AssemblyFailure.RECENTLY_FAILED)
                harness.handler
                    .assembleAndWait(2, AssemblyTrigger.COLD, minVersion = 1)
                    .shouldBeInstanceOf<AssemblyOutcome.Ready>()
                harness.productCardReader.calls.size shouldBe 2

                harness.monotonicClock.advance(Duration.ofMillis(3_000))
                harness.handler
                    .assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                    .shouldBeInstanceOf<AssemblyOutcome.Ready>()
            }

            it("실패 이력은 시도 간격이 지난 뒤 다음 요청 때 정리되어 쌓이지 않는다") {
                val harness = harnessWith(listOf(1))
                (2L..4L).forEach { id ->
                    every { harness.exhibitionRepository.find(id) } returns
                        exhibitionOf(listOf(sectionOf(listOf(1)))).copy(id = id)
                }
                harness.productCardReader.failOnCall = 1
                harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                failureHistoryOf(harness.lane).keys shouldBe setOf(1L)

                harness.monotonicClock.advance(Duration.ofMillis(5_100))
                harness.handler.assembleAndWait(2, AssemblyTrigger.COLD, minVersion = 1)

                failureHistoryOf(harness.lane).keys.shouldBeEmpty()
            }

            it("조립 줄을 닫으면 새 작업을 받지 않는다") {
                val harness = harnessWith(listOf(1))
                harness.lane.close()

                harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1) shouldBe
                    AssemblyOutcome.Failed(AssemblyFailure.QUEUE_FULL)
            }

            it("큐가 가득 차면 새 작업은 거절한다") {
                val harness = harnessWith(listOf(1), queueCapacity = 1)
                (2L..4L).forEach { id ->
                    every { harness.exhibitionRepository.find(id) } returns
                        exhibitionOf(listOf(sectionOf(listOf(1)))).copy(id = id)
                }
                harness.productCardReader.gate = CountDownLatch(1)
                harness.productCardReader.entered = CountDownLatch(1)
                val running = CompletableFuture.supplyAsync {
                    harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                }
                harness.productCardReader.entered?.await()
                val queued = CompletableFuture.supplyAsync {
                    harness.handler.assembleAndWait(2, AssemblyTrigger.COLD, minVersion = 1)
                }
                harness.awaitUntil { harness.lane.queuedCount() == 1 }

                harness.handler.assembleAndWait(3, AssemblyTrigger.COLD, minVersion = 1) shouldBe
                    AssemblyOutcome.Failed(AssemblyFailure.QUEUE_FULL)
                harness.productCardReader.gate?.countDown()
                running.get()
                queued.get()
            }
        }

        describe("기한") {
            it("기한이 끝나면 다음 청크를 부르지 않고 만료로 끝난다") {
                val harness = harnessWith((1L..150L).toList())
                harness.productCardReader.gate = CountDownLatch(1)
                harness.productCardReader.entered = CountDownLatch(1)
                val outcome = CompletableFuture.supplyAsync {
                    harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                }
                harness.productCardReader.entered?.await()
                harness.monotonicClock.advance(Duration.ofMillis(1_600))
                harness.productCardReader.gate?.countDown()

                outcome.get() shouldBe AssemblyOutcome.Failed(AssemblyFailure.EXPIRED)
                harness.productCardReader.calls.map { call -> call.size } shouldBe listOf(100)
                harness.snapshotStore.local.isEmpty() shouldBe true
                harness.statistics.countOf(ViewingMetric.ASSEMBLIES, "cold", "expired") shouldBe 1
            }

            it("Redis를 읽는 사이 기한이 끝나면 DB도 상품 원본도 부르지 않는다") {
                val harness = harnessWith(listOf(1))
                harness.snapshotStore.onFindShared = { harness.monotonicClock.advance(Duration.ofMillis(1_600)) }

                harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1) shouldBe
                    AssemblyOutcome.Failed(AssemblyFailure.EXPIRED)

                verify(exactly = 0) { harness.exhibitionRepository.find(any()) }
                harness.productCardReader.calls.shouldBeEmpty()
            }

            it("DB를 읽는 사이 기한이 끝나면 상품 원본을 부르지 않는다") {
                val harness = harnessWith(listOf(1))
                val exhibition = exhibitionOf(listOf(sectionOf(listOf(1))), version = 7)
                every { harness.exhibitionRepository.find(1) } answers {
                    harness.monotonicClock.advance(Duration.ofMillis(1_600))
                    exhibition
                }

                harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1) shouldBe
                    AssemblyOutcome.Failed(AssemblyFailure.EXPIRED)

                harness.productCardReader.calls.shouldBeEmpty()
            }

            it("마지막 청크가 기한을 넘겨 끝나도 다 만든 값은 저장한다") {
                val harness = harnessWith(listOf(1))
                harness.productCardReader.gate = CountDownLatch(1)
                harness.productCardReader.entered = CountDownLatch(1)
                val outcome = CompletableFuture.supplyAsync {
                    harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                }
                harness.productCardReader.entered?.await()
                harness.monotonicClock.advance(Duration.ofMillis(1_600))
                harness.productCardReader.gate?.countDown()

                outcome.get().shouldBeInstanceOf<AssemblyOutcome.Ready>()
                harness.snapshotStore.local[1]?.version shouldBe 7
            }
        }

        describe("편집이 겹친 조립") {
            fun heldAssembly(harness: AssemblyHarness): CompletableFuture<AssemblyOutcome> {
                harness.productCardReader.gate = CountDownLatch(1)
                harness.productCardReader.entered = CountDownLatch(1)
                val outcome = CompletableFuture.supplyAsync {
                    harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)
                }
                harness.productCardReader.entered?.await()
                return outcome
            }

            it("조립 중에 더 높은 버전을 요구받으면 끝난 직후 한 번 따라잡아 새 값을 낸다") {
                val harness = harnessWith(listOf(1))
                val outcome = heldAssembly(harness)
                harness.exhibitionExists(exhibitionOf(listOf(sectionOf(listOf(1))), version = 8))
                harness.handler.refreshInBackground(1, AssemblyTrigger.PRIME, minVersion = 8)
                harness.productCardReader.gate?.countDown()

                outcome
                    .get()
                    .shouldBeInstanceOf<AssemblyOutcome.Ready>()
                    .snapshot.version shouldBe 8
                harness.productCardReader.calls.size shouldBe 2
                harness.snapshotStore.local[1]?.version shouldBe 8
                harness.statistics.countOf(ViewingMetric.ASSEMBLIES, "cold", "ok") shouldBe 1
                harness.statistics.countOf(ViewingMetric.ASSEMBLIES, "version", "ok") shouldBe 1
            }

            it("요구 버전이 이미 채워진 조립 뒤에는 따라잡지 않는다") {
                val harness = harnessWith(listOf(1))
                val outcome = heldAssembly(harness)
                harness.handler.refreshInBackground(1, AssemblyTrigger.PRIME, minVersion = 7)
                harness.productCardReader.gate?.countDown()

                outcome
                    .get()
                    .shouldBeInstanceOf<AssemblyOutcome.Ready>()
                    .snapshot.version shouldBe 7
                harness.productCardReader.calls.size shouldBe 1
            }

            it("따라잡기가 실패하면 먼저 만든 값을 그대로 낸다") {
                val harness = harnessWith(listOf(1))
                val outcome = heldAssembly(harness)
                harness.exhibitionExists(exhibitionOf(listOf(sectionOf(listOf(1))), version = 8))
                harness.handler.refreshInBackground(1, AssemblyTrigger.PRIME, minVersion = 8)
                harness.productCardReader.failOnCall = 2
                harness.productCardReader.gate?.countDown()

                outcome
                    .get()
                    .shouldBeInstanceOf<AssemblyOutcome.Ready>()
                    .snapshot.version shouldBe 7
                harness.productCardReader.calls.size shouldBe 2
            }

            it("Redis가 더 새 값을 이미 갖고 있으면 그 승자를 채택하고 거부된 값은 로컬에 넣지 않는다") {
                val harness = harnessWith(listOf(1))
                val outcome = heldAssembly(harness)
                val winner = ExhibitionSnapshotFixture.snapshotOf(version = 9, observedAt = harness.clock.instant())
                harness.snapshotStore.shared[1] = winner
                harness.productCardReader.gate?.countDown()

                outcome.get() shouldBe AssemblyOutcome.Ready(winner)
                harness.snapshotStore.local[1] shouldBe winner
            }

            it("Redis를 못 쓸 때만 조립 결과를 로컬에 둔다") {
                val harness = harnessWith(listOf(1))
                harness.snapshotStore.sharedDown = true

                harness.handler.assembleAndWait(1, AssemblyTrigger.COLD, minVersion = 1)

                harness.snapshotStore.local[1]?.version shouldBe 7
                harness.snapshotStore.shared.isEmpty() shouldBe true
            }
        }

        describe("공개 검사") {
            it("검사는 카드 수를 주고 값을 저장하지 않으며 커밋 뒤 새 버전으로 게시한다") {
                val harness = harnessWith(listOf(1, 2))
                val exhibition =
                    exhibitionOf(listOf(sectionOf(listOf(1, 2))), status = DisplayStatus.DRAFT, version = 4)

                val checked = harness.handler.check(exhibition)

                checked.cardCount shouldBe 2
                harness.snapshotStore.local.isEmpty() shouldBe true

                checked.storeCommitted(5)

                harness.snapshotStore.local[1]?.version shouldBe 5
                harness.snapshotStore.shared[1]?.cardCount shouldBe 2
                harness.productCardReader.calls.size shouldBe 1
            }

            it("겹친 두 검사는 각자 받은 결과로 게시하고 서로의 값을 덮지 않는다") {
                val harness = harnessWith(listOf(1, 2))
                val first = harness.handler.check(exhibitionOf(listOf(sectionOf(listOf(1, 2))), version = 4))
                val second = harness.handler.check(exhibitionOf(listOf(sectionOf(listOf(1))), version = 5))

                first.storeCommitted(5)
                harness.snapshotStore.shared[1]?.cardCount shouldBe 2
                second.storeCommitted(6)

                harness.snapshotStore.shared[1]?.version shouldBe 6
                harness.snapshotStore.shared[1]?.cardCount shouldBe 1
            }

            it("게시할 본문이 크기 한도를 넘으면 커밋 전에 공개를 거절하고 아무것도 저장하지 않는다") {
                val harness = harnessWith(listOf(1))
                harness.snapshotStore.tooLarge = true

                shouldThrow<ExhibitionNotPublishableException> {
                    harness.handler.check(exhibitionOf(listOf(sectionOf(listOf(1))), status = DisplayStatus.DRAFT))
                }

                harness.snapshotStore.local.isEmpty() shouldBe true
                harness.snapshotStore.shared.isEmpty() shouldBe true
            }

            it("상품 원본을 못 읽으면 검사는 예외다") {
                val harness = harnessWith(listOf(1))
                harness.productCardReader.failOnCall = 1

                shouldThrow<ExhibitionProductsUnavailableException> {
                    harness.handler.check(exhibitionOf(listOf(sectionOf(listOf(1)))))
                }
            }
        }
    }) {
    companion object {
        private const val WAITERS = 200

        @Suppress("UNCHECKED_CAST")
        private fun failureHistoryOf(lane: AssemblyLaneHandler): Map<Long, Long> {
            val field = AssemblyLaneHandler::class.java.getDeclaredField("failedAtNanos")
            field.isAccessible = true
            return field.get(lane) as Map<Long, Long>
        }
    }
}
