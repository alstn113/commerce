package com.commerce.display.fault

import com.commerce.display.DisplayEnv
import com.commerce.display.DisplayFaultEnv
import com.commerce.display.DisplayIntegrationTest
import com.commerce.display.SectionFixture
import com.commerce.display.viewing.application.ViewingStatistics
import com.commerce.display.viewing.domain.ViewingMetric
import com.commerce.support.consistently
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

class DisplayRedisOutageIT : DisplayIntegrationTest() {
    @AfterEach
    fun resume() {
        DisplayFaultEnv.resumeRedis(DisplayEnv.redis)
    }

    @Test
    fun `Redis가 멈추면 로컬 카드로 계속 주고 콜드는 직접 조립해 주며 복구 뒤 일괄 워밍은 없다`() {
        orderStub.product(1)
        val warm = insertExhibition(listOf(SectionFixture(listOf(1))))
        val cold = insertExhibition(listOf(SectionFixture(listOf(1))))
        displayApi.get("/api/v1/display/exhibitions/$warm").status shouldBe 200
        val statistics = bean(ViewingStatistics::class.java)
        val errorsBefore = statistics.countOf(ViewingMetric.CACHE_REQUESTS, "redis", "error")
        orderStub.lookupRequests.clear()

        DisplayFaultEnv.pauseRedis(DisplayEnv.redis)

        displayApi.get("/api/v1/display/exhibitions/$warm").status shouldBe 200
        val direct = displayApi.get("/api/v1/display/exhibitions/$cold")
        direct.status shouldBe 200
        orderStub.lookupRequests.size shouldBe 1
        (statistics.countOf(ViewingMetric.CACHE_REQUESTS, "redis", "error") > errorsBefore) shouldBe true

        DisplayFaultEnv.resumeRedis(DisplayEnv.redis)
        consistently(RECOVERY_WINDOW_MILLIS) { orderStub.lookupRequests.size shouldBe 1 }
        displayApi.get("/api/v1/display/exhibitions/$cold").status shouldBe 200
        orderStub.lookupRequests.size shouldBe 1
    }

    companion object {
        private const val RECOVERY_WINDOW_MILLIS = 500L
    }
}
