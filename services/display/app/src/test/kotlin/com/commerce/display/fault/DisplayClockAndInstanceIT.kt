package com.commerce.display.fault

import com.commerce.display.DisplayEnv
import com.commerce.display.DisplayIntegrationTest
import com.commerce.display.OffsetClock
import com.commerce.display.SectionFixture
import com.commerce.display.viewing.application.AssemblyLaneHandler
import com.commerce.display.viewing.application.ViewingStatistics
import com.commerce.display.viewing.domain.AssemblyFailure
import com.commerce.display.viewing.domain.AssemblyOutcome
import com.commerce.display.viewing.domain.AssemblyTrigger
import com.commerce.support.Http
import com.commerce.support.TestClock
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration

class DisplayClockAndInstanceIT : DisplayIntegrationTest() {
    @Test
    fun `인스턴스 시계가 DB와 크게 어긋나도 200으로 내고 어긋남은 지표 값으로만 남긴다`() {
        orderStub.product(1)
        val now = Clock.systemUTC().instant()
        val id = insertExhibition(
            sections = listOf(
                SectionFixture(listOf(1), startAt = now.minusSeconds(3_600), endAt = now.plusSeconds(3_600)),
            ),
            startAt = now.minusSeconds(3_600),
            endAt = now.plusSeconds(3_600),
        )
        val skewed = DisplayEnv.startApp(OffsetClock(Clock.systemUTC(), Duration.ofSeconds(2)), DisplayEnv.databaseUrl)
        try {
            val response = Http { DisplayEnv.urlOf(skewed) }.get("/api/v1/display/exhibitions/$id")

            response.status shouldBe 200
            skewed
                .getBean(ViewingStatistics::class.java)
                .clockOffset()
                .abs()
                .toMillis() shouldBeGreaterThan 1_000L
        } finally {
            DisplayEnv.stopApp(skewed)
        }
    }

    @Test
    fun `예약 경계는 시계가 1초 앞선 서버가 1초 일찍 열고 1초 일찍 닫으며 정각은 시작만 포함한다`() {
        orderStub.product(1)
        val now = TestClock.instant()
        val start = now.plusSeconds(1)
        val end = now.plusSeconds(3)
        val id = insertExhibition(
            sections = listOf(SectionFixture(listOf(1), startAt = start, endAt = end)),
            startAt = start,
            endAt = end,
        )
        DisplayEnv.secondApp
        val path = "/api/v1/display/exhibitions/$id"

        displayApi.get(path).status shouldBe 404
        secondDisplayApi.get(path).status shouldBe 200
        TestClock.advance(Duration.ofSeconds(1))
        displayApi.get(path).status shouldBe 200
        secondDisplayApi.get(path).status shouldBe 200
        TestClock.advance(Duration.ofSeconds(1))
        displayApi.get(path).status shouldBe 200
        secondDisplayApi.get(path).status shouldBe 404
        TestClock.advance(Duration.ofSeconds(1))
        displayApi.get(path).status shouldBe 404
    }

    @Test
    fun `display 한 대가 빠져도 남은 서버가 카드를 계속 주고 order 조회를 늘리지 않는다`() {
        orderStub.product(1)
        val id = insertExhibition(listOf(SectionFixture(listOf(1))))
        val leaving = DisplayEnv.startApp(TestClock)
        displayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 200
        Http { DisplayEnv.urlOf(leaving) }.get("/api/v1/display/exhibitions/$id").status shouldBe 200
        val lookups = orderStub.lookupRequests.size

        DisplayEnv.stopApp(leaving)

        displayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 200
        orderStub.lookupRequests.size shouldBe lookups
    }

    @Test
    fun `서버가 내려가면 조립 줄도 닫혀 새 작업을 받지 않는다`() {
        val leaving = DisplayEnv.startApp(TestClock)
        val lane = leaving.getBean(AssemblyLaneHandler::class.java)

        DisplayEnv.stopApp(leaving)

        lane.submitIndependent(1, AssemblyTrigger.COLD) { AssemblyOutcome.NotFound }.get() shouldBe
            AssemblyOutcome.Failed(AssemblyFailure.QUEUE_FULL)
    }
}
