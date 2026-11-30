package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.PAGE_END
import com.daon.commerce.display.exhibition.domain.PAGE_START
import com.daon.commerce.display.exhibition.domain.exhibitionOf
import com.daon.commerce.display.exhibition.domain.sectionOf
import com.daon.commerce.display.viewing.application.dto.GetExhibitionQuery
import com.daon.commerce.display.viewing.application.dto.GetExhibitionResult
import com.daon.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import com.daon.commerce.display.viewing.domain.ViewingMetric
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException

class GetExhibitionServiceTest :
    DescribeSpec({
        val query = GetExhibitionQuery(1)

        fun fixture(
            productIds: List<Long> = listOf(1, 2),
            clockStart: Instant = PAGE_START.plusSeconds(3_600),
        ): Pair<AssemblyHarness, FakeExhibitionHeadReader> {
            val harness = AssemblyHarness()
            harness.clock.advance(Duration.between(harness.clock.instant(), clockStart))
            harness.exhibitionExists(exhibitionOf(listOf(sectionOf(productIds)), version = 7))
            productIds.forEach { productId -> harness.productCardReader.onSale(productId) }
            val head = FakeExhibitionHeadReader(harness.monotonicClock)
            head.always(head.readingOf(startAt = PAGE_START, endAt = PAGE_END))
            return harness to head
        }

        fun serviceOf(harness: AssemblyHarness, head: FakeExhibitionHeadReader): GetExhibitionService {
            return GetExhibitionService(
                headConfirmationHandler = HeadConfirmationHandler(head, harness.monotonicClock, harness.policy),
                exhibitionSnapshotStore = harness.snapshotStore,
                assembleExhibitionHandler = harness.handler,
                viewingPolicy = harness.policy,
                viewingStatistics = harness.statistics,
                clock = harness.clock,
            )
        }

        describe("공개 판정") {
            it("공개 중이고 창 안이면 콜드에서 조립해 200을 낸다") {
                val (harness, head) = fixture()

                val result = serviceOf(harness, head)(query)

                result.version shouldBe 7
                result.stale shouldBe false
                result.sections.single().items.map { item -> item.productId } shouldBe listOf(1L, 2L)
                result.sections.single().items.map { item -> item.soldOut } shouldBe listOf(false, false)
                harness.productCardReader.calls.size shouldBe 1
                harness.statistics.countOf(ViewingMetric.EXHIBITION_RESPONSES, "served") shouldBe 1
            }

            it("없음·초안·중단은 404다") {
                val (harness, head) = fixture()
                val service = serviceOf(harness, head)

                head.always(head.absent())
                shouldThrow<ExhibitionNotFoundException> { service(query) }
                listOf(DisplayStatus.DRAFT, DisplayStatus.SUSPENDED).forEach { status ->
                    head.always(head.readingOf(PAGE_START, PAGE_END, status = status))
                    shouldThrow<ExhibitionNotFoundException> { service(query) }
                }

                harness.productCardReader.calls.shouldBeEmpty()
                harness.statistics.countOf(ViewingMetric.EXHIBITION_RESPONSES, "not_visible") shouldBe 3
            }

            it("시작 정각은 포함하고 종료 정각은 제외한다") {
                val (harness, head) = fixture()
                val now = harness.clock.instant()
                val service = serviceOf(harness, head)

                head.always(head.readingOf(startAt = now, endAt = now.plusSeconds(60)))
                service(query).version shouldBe 7
                head.always(head.readingOf(startAt = now.plusMillis(1), endAt = now.plusSeconds(60)))
                shouldThrow<ExhibitionNotFoundException> { service(query) }
                head.always(head.readingOf(startAt = now.minusSeconds(60), endAt = now))
                shouldThrow<ExhibitionNotFoundException> { service(query) }
            }

            it("머리 확인이 10초를 넘었거나 읽을 수 없으면 503이고 낡은 200을 주지 않는다") {
                val (harness, head) = fixture()
                val service = serviceOf(harness, head)
                service(query)

                head.always(head.readingOf(PAGE_START, PAGE_END, confirmedAge = Duration.ofMillis(10_001)))
                shouldThrow<ExhibitionUnavailableException> { service(query) }
                head.always(head.readingOf(PAGE_START, PAGE_END, confirmedAge = Duration.ofSeconds(10)))
                service(query).version shouldBe 7
                head.failure = ExhibitionUnavailableException("db is down")
                shouldThrow<ExhibitionUnavailableException> { service(query) }
            }

            it("인스턴스 시계가 DB와 1초보다 더 어긋나면 503이다") {
                val (harness, head) = fixture()
                val service = serviceOf(harness, head)

                head.always(head.readingOf(PAGE_START, PAGE_END, clockOffset = Duration.ofMillis(1_001)))
                shouldThrow<ExhibitionUnavailableException> { service(query) }
                head.always(head.readingOf(PAGE_START, PAGE_END, clockOffset = Duration.ofMillis(-1_001)))
                shouldThrow<ExhibitionUnavailableException> { service(query) }
                head.always(head.readingOf(PAGE_START, PAGE_END, clockOffset = Duration.ofMillis(1_000)))
                service(query).version shouldBe 7
            }
        }

        describe("카드 버전과 나이") {
            it("카드가 floor보다 낮으면 새로 만들고 못 만들면 이전 카드를 내지 않고 503이다") {
                val (harness, head) = fixture()
                val service = serviceOf(harness, head)
                service(query)
                head.always(head.readingOf(PAGE_START, PAGE_END, contentVersion = 10, minServeVersion = 10))
                harness.exhibitionExists(exhibitionOf(listOf(sectionOf(listOf(1))), version = 10))
                harness.productCardReader.failOnCall = 2

                shouldThrow<ExhibitionUnavailableException> { service(query) }
                harness.snapshotStore.local[1]?.version shouldBe 7
            }

            it("카드가 floor 이상이나 머리보다 낮으면 이전 카드를 stale로 내고 백그라운드로 새로 만든다") {
                val (harness, head) = fixture()
                val service = serviceOf(harness, head)
                service(query)
                head.always(head.readingOf(PAGE_START, PAGE_END, contentVersion = 8, minServeVersion = 1))
                harness.exhibitionExists(exhibitionOf(listOf(sectionOf(listOf(1, 2, 3))), version = 8))
                harness.productCardReader.onSale(3)

                val result = service(query)

                result.stale shouldBe true
                result.version shouldBe 7
                head.freshReads shouldBe 0
                harness.awaitUntil { harness.snapshotStore.local[1]?.version == 8L }
                harness.statistics.countOf(ViewingMetric.EXHIBITION_RESPONSES, "stale") shouldBe 1
            }

            it("카드 나이가 120초를 넘으면 새로 만들고 못 만들면 503이다") {
                val (harness, head) = fixture()
                val service = serviceOf(harness, head)
                service(query)
                harness.clock.advance(Duration.ofSeconds(121))
                harness.productCardReader.failOnCall = 2

                shouldThrow<ExhibitionUnavailableException> { service(query) }
            }

            it("120초 안이면 order가 죽어 있어도 낡은 카드를 준다") {
                val (harness, head) = fixture()
                val service = serviceOf(harness, head)
                service(query)
                harness.clock.advance(Duration.ofSeconds(120))
                harness.productCardReader.failOnCall = 2

                service(query).version shouldBe 7
            }

            it("품절 관측이 60초를 넘으면 soldOut이 null이다") {
                val (harness, head) = fixture()
                harness.productCardReader.onSale(1, purchasable = false)
                val service = serviceOf(harness, head)
                service(query).sections.single().items.map { item -> item.soldOut } shouldBe listOf(true, false)
                val refreshGate = CountDownLatch(1)
                harness.productCardReader.gate = refreshGate

                harness.clock.advance(Duration.ofSeconds(60))
                service(query).sections.single().items.map { item -> item.soldOut } shouldBe listOf(true, false)
                harness.clock.advance(Duration.ofSeconds(1))
                service(query).sections.single().items.map { item -> item.soldOut } shouldBe listOf(null, null)
                refreshGate.countDown()
            }

            it("조립을 기다리는 동안 철회되면 200을 확정하기 전에 다시 확인해 404다") {
                val (harness, head) = fixture()
                head.readings.clear()
                head.readings += head.readingOf(PAGE_START, PAGE_END)
                head.readings += head.readingOf(PAGE_START, PAGE_END, status = DisplayStatus.SUSPENDED)
                head.reads = 0

                shouldThrow<ExhibitionNotFoundException> { serviceOf(harness, head)(query) }
            }

            it("soft 만료 전에는 갱신을 요청하지 않고 만료 뒤에는 요청한다") {
                val (harness, head) = fixture()
                val service = serviceOf(harness, head)
                service(query)

                harness.clock.advance(Duration.ofSeconds(29))
                service(query)
                harness.productCardReader.calls.size shouldBe 1

                harness.clock.advance(Duration.ofSeconds(7))
                service(query)
                harness.awaitUntil { harness.productCardReader.calls.size == 2 }
            }
        }

        describe("머리보다 새 카드") {
            fun withNewerShared(version: Long): Pair<AssemblyHarness, FakeExhibitionHeadReader> {
                val (harness, head) = fixture()
                harness.snapshotStore.shared[1] =
                    ExhibitionSnapshotFixture.snapshotOf(version = version, observedAt = harness.clock.instant())
                head.always(head.readingOf(PAGE_START, PAGE_END, contentVersion = 7, minServeVersion = 1))
                return harness to head
            }

            it("낡은 머리(v7)로 Redis의 새 카드(v10)를 승인하지 않고 쓰기 DB 머리를 다시 읽어 예약 시각 전이면 404다") {
                val (harness, head) = withNewerShared(version = 10)
                val now = harness.clock.instant()
                head.freshReading = head.readingOf(
                    startAt = now.plusSeconds(3_600),
                    endAt = PAGE_END,
                    contentVersion = 10,
                    minServeVersion = 10,
                )

                shouldThrow<ExhibitionNotFoundException> { serviceOf(harness, head)(query) }

                head.freshReads shouldBe 1
            }

            it("다시 읽은 머리가 새 카드를 승인하면 200으로 낸다") {
                val (harness, head) = withNewerShared(version = 10)
                head.freshReading = head.readingOf(PAGE_START, PAGE_END, contentVersion = 10, minServeVersion = 10)

                val result = serviceOf(harness, head)(query)

                result.version shouldBe 10
                result.stale shouldBe false
                head.freshReads shouldBe 1
            }

            it("다시 읽어도 머리가 새 카드를 승인하지 못하면 503이다") {
                val (harness, head) = withNewerShared(version = 10)
                head.freshReading = head.readingOf(PAGE_START, PAGE_END, contentVersion = 7, minServeVersion = 1)

                shouldThrow<ExhibitionUnavailableException> { serviceOf(harness, head)(query) }
            }

            it("로컬 카드가 머리보다 새로워도 같은 규칙이라 쓰기 DB 머리를 다시 읽는다") {
                val (harness, head) = fixture()
                harness.snapshotStore.local[1] =
                    ExhibitionSnapshotFixture.snapshotOf(version = 10, observedAt = harness.clock.instant())
                head.always(head.readingOf(PAGE_START, PAGE_END, contentVersion = 7, minServeVersion = 1))
                head.freshReading = head.readingOf(PAGE_START, PAGE_END, contentVersion = 10, minServeVersion = 10)

                serviceOf(harness, head)(query).version shouldBe 10

                head.freshReads shouldBe 1
                harness.productCardReader.calls.size shouldBe 0
            }

            it("쓰기 DB 머리를 다시 읽지 못하면 새 카드를 내지 않고 503이다") {
                val (harness, head) = withNewerShared(version = 10)
                head.freshFailure = ExhibitionUnavailableException("db is down")

                shouldThrow<ExhibitionUnavailableException> { serviceOf(harness, head)(query) }
            }
        }

        describe("응답 확정 시점") {
            fun whileAssembling(
                harness: AssemblyHarness,
                head: FakeExhibitionHeadReader,
                meanwhile: () -> Unit,
            ): CompletableFuture<GetExhibitionResult> {
                harness.productCardReader.entered = CountDownLatch(1)
                harness.productCardReader.gate = CountDownLatch(1)
                val response = CompletableFuture.supplyAsync { serviceOf(harness, head)(query) }
                harness.productCardReader.entered?.await()
                meanwhile()
                harness.productCardReader.gate?.countDown()
                return response
            }

            it("조립을 기다리는 사이 지면 종료 시각을 넘기면 200을 확정하지 않고 404다") {
                val (harness, head) = fixture()
                head.always(head.readingOf(PAGE_START, harness.clock.instant().plusMillis(1_200)))

                val response = whileAssembling(harness, head) { harness.clock.advance(Duration.ofMillis(1_400)) }

                shouldThrow<ExecutionException> { response.get() }
                    .cause
                    .shouldBeInstanceOf<ExhibitionNotFoundException>()
            }

            it("조립을 기다리는 사이 머리 확인이 10초를 넘기면 200을 확정하지 않고 503이다") {
                val (harness, head) = fixture()

                val response =
                    whileAssembling(harness, head) { harness.monotonicClock.advance(Duration.ofMillis(10_500)) }

                shouldThrow<ExecutionException> { response.get() }
                    .cause
                    .shouldBeInstanceOf<ExhibitionUnavailableException>()
            }

            it("조립을 기다리는 사이 종료까지 1초가 안 남으면 200이어도 max-age는 0이라 no-store 대상이다") {
                val (harness, head) = fixture()
                head.always(head.readingOf(PAGE_START, harness.clock.instant().plusMillis(1_200)))

                val response = whileAssembling(harness, head) { harness.clock.advance(Duration.ofMillis(400)) }

                response.get().maxAge shouldBe Duration.ZERO
            }
        }

        describe("응답 시간 상한") {
            fun maxAgeAt(harness: AssemblyHarness, head: FakeExhibitionHeadReader): Long {
                return serviceOf(harness, head)(query).maxAge.seconds
            }

            it("보통은 3초다") {
                val (harness, head) = fixture()

                maxAgeAt(harness, head) shouldBe 3
            }

            it("머리 확인 나이로 남은 유효 시간이 줄면 내림한 만큼이다") {
                val (harness, head) = fixture()
                head.always(head.readingOf(PAGE_START, PAGE_END, confirmedAge = Duration.ofMillis(8_500)))

                maxAgeAt(harness, head) shouldBe 1
                head.always(head.readingOf(PAGE_START, PAGE_END, confirmedAge = Duration.ofMillis(9_999)))
                maxAgeAt(harness, head) shouldBe 0
            }

            it("지면 종료와 다음 구좌 경계가 가까우면 그만큼이다") {
                val (harness, head) = fixture()
                val now = harness.clock.instant()
                head.always(head.readingOf(PAGE_START, now.plusMillis(2_400)))

                maxAgeAt(harness, head) shouldBe 2
            }

            it("카드 제공 기한이 얼마 안 남으면 그만큼이고 0이면 no-store 대상이다") {
                val (harness, head) = fixture()
                val service = serviceOf(harness, head)
                service(query)
                harness.productCardReader.failOnCall = 2
                harness.clock.advance(Duration.ofMillis(118_500))

                service(query).maxAge.seconds shouldBe 1
                harness.clock.advance(Duration.ofMillis(1_100))
                service(query).maxAge.seconds shouldBe 0
            }

            it("품절 값을 아는 마지막 구간에서는 60초 경계까지로 줄고 모르게 된 뒤에는 다시 3초다") {
                val (harness, head) = fixture()
                val service = serviceOf(harness, head)
                service(query)
                harness.productCardReader.failOnCall = 2

                harness.clock.advance(Duration.ofMillis(57_500))
                service(query).maxAge.seconds shouldBe 2
                harness.clock.advance(Duration.ofMillis(1_500))
                service(query).maxAge.seconds shouldBe 1
                harness.clock.advance(Duration.ofMillis(600))
                service(query).maxAge shouldBe Duration.ZERO
                harness.clock.advance(Duration.ofMillis(1_000))
                service(query).maxAge.seconds shouldBe 3
            }

            it("공개 중 지면이 통째로 비면 sections가 빈 200이다") {
                val (harness, head) = fixture()
                val now = harness.clock.instant()
                harness.exhibitionExists(
                    exhibitionOf(
                        listOf(sectionOf(listOf(1), startAt = PAGE_START, endAt = now.minusSeconds(60))),
                        version = 7,
                    ),
                )

                val result = serviceOf(harness, head)(query)

                result.sections.shouldBeEmpty()
                harness.statistics.countOf(ViewingMetric.EXHIBITION_RESPONSES, "empty") shouldBe 1
            }
        }
    })
