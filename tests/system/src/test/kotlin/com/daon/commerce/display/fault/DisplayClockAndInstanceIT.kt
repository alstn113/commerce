package com.daon.commerce.display.fault

import com.daon.commerce.display.viewing.application.AssemblyLaneHandler
import com.daon.commerce.display.viewing.domain.AssemblyFailure
import com.daon.commerce.display.viewing.domain.AssemblyOutcome
import com.daon.commerce.display.viewing.domain.AssemblyTrigger
import com.daon.commerce.system.support.AbstractDisplayTest
import com.daon.commerce.system.support.DisplayEnv
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.Http
import com.daon.commerce.system.support.OffsetClock
import com.daon.commerce.system.support.SectionFixture
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration

class DisplayClockAndInstanceIT : AbstractDisplayTest() {
    @Test
    fun `인스턴스 시계가 DB와 1초보다 더 어긋나면 503이고 안쪽이면 200이다`() {
        orderStub.product(1)
        val now = Clock.systemUTC().instant()
        val id = insertExhibition(
            sections = listOf(
                SectionFixture(listOf(1), startAt = now.minusSeconds(3_600), endAt = now.plusSeconds(3_600)),
            ),
            startAt = now.minusSeconds(3_600),
            endAt = now.plusSeconds(3_600),
        )
        val skewed = DisplayEnv.startApp(
            OffsetClock(Clock.systemUTC(), Duration.ofSeconds(2)),
            Env.url("display_db"),
            CLOCK_CHECK,
        )
        val aligned = DisplayEnv.startApp(
            OffsetClock(Clock.systemUTC(), Duration.ofMillis(300)),
            Env.url("display_db"),
            CLOCK_CHECK,
        )
        try {
            val skewedResponse = Http { DisplayEnv.urlOf(skewed) }.get("/display/exhibitions/$id")
            val alignedResponse = Http { DisplayEnv.urlOf(aligned) }.get("/display/exhibitions/$id")

            skewedResponse.status shouldBe 503
            skewedResponse.map["code"] shouldBe "EXHIBITION_UNAVAILABLE"
            alignedResponse.status shouldBe 200
        } finally {
            DisplayEnv.stopApp(skewed)
            DisplayEnv.stopApp(aligned)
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
        val path = "/display/exhibitions/$id"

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
        displayApi.get("/display/exhibitions/$id").status shouldBe 200
        Http { DisplayEnv.urlOf(leaving) }.get("/display/exhibitions/$id").status shouldBe 200
        val lookups = orderStub.lookupRequests.size

        DisplayEnv.stopApp(leaving)

        displayApi.get("/display/exhibitions/$id").status shouldBe 200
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

    companion object {
        private const val CLOCK_CHECK = "--display.clock.check-enabled=true"
    }
}
