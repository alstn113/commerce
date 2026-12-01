package com.commerce.display.viewing.application

import com.commerce.display.DisplayIntegrationTest
import com.commerce.display.SectionFixture
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class PrimeUpcomingExhibitionsIT : DisplayIntegrationTest() {
    private val primeUpcomingExhibitionsService by lazy { bean(PrimeUpcomingExhibitionsService::class.java) }

    @Test
    fun `시작 60초 안의 공개 지면만 미리 만들어 두어 열리는 순간 첫 요청이 order를 기다리지 않는다`() {
        orderStub.product(1)
        val now = TestClock.instant()
        val soon = insertExhibition(
            listOf(SectionFixture(listOf(1), startAt = now.plusSeconds(30), endAt = now.plusSeconds(3_600))),
            startAt = now.plusSeconds(30),
            endAt = now.plusSeconds(3_600),
        )
        insertExhibition(
            listOf(SectionFixture(listOf(1), startAt = now.plusSeconds(120), endAt = now.plusSeconds(3_600))),
            startAt = now.plusSeconds(120),
            endAt = now.plusSeconds(3_600),
        )
        insertExhibition(
            listOf(SectionFixture(listOf(1), startAt = now.plusSeconds(20), endAt = now.plusSeconds(3_600))),
            status = "DRAFT",
            startAt = now.plusSeconds(20),
            endAt = now.plusSeconds(3_600),
        )

        primeUpcomingExhibitionsService() shouldBe 1
        eventually { orderStub.lookupRequests.size shouldBe 1 }
        eventually { primeUpcomingExhibitionsService() shouldBe 0 }
        displayApi.get("/api/v1/display/exhibitions/$soon").status shouldBe 404
        TestClock.advance(Duration.ofSeconds(30))
        val opened = displayApi.get("/api/v1/display/exhibitions/$soon")

        opened.status shouldBe 200
        orderStub.lookupRequests.size shouldBe 1
    }
}
