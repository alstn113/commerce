package com.commerce.display.fault

import com.commerce.display.DisplayEnv
import com.commerce.display.DisplayIntegrationTest
import com.commerce.display.SectionFixture
import com.commerce.display.viewing.application.ViewingStatistics
import com.commerce.display.viewing.domain.ViewingMetric
import com.commerce.display.viewing.infra.order.OrderDisplayProductAdapter
import com.commerce.support.Http
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.matchers.longs.shouldBeInRange
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import java.time.Duration
import java.util.concurrent.CountDownLatch

class DisplayOrderOutageIT : DisplayIntegrationTest() {
    @Test
    fun `order가 느려 읽기 기한을 넘기면 TIMEOUT으로 세고 만든 카드가 있으면 낡은 카드를 준다`() {
        orderStub.product(1)
        val id = insertExhibition(listOf(SectionFixture(listOf(1))))
        displayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 200
        val statistics = bean(ViewingStatistics::class.java)
        val before = statistics.countOf(ViewingMetric.ORDER_LOOKUPS, "timeout")
        orderStub.delayMillis = SLOW_MILLIS

        TestClockAdvance.pastSoft()

        eventually {
            displayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 200
            (statistics.countOf(ViewingMetric.ORDER_LOOKUPS, "timeout") > before) shouldBe true
        }
    }

    @Test
    fun `콜드인데 order가 느려 조립 대기 기한 안에 만들지 못하면 503이고 끝난 조립은 다음 요청이 쓴다`() {
        orderStub.product(1)
        val context = DisplayEnv.startApp(
            TestClock,
            DisplayEnv.databaseUrl,
            "--display.cache.assembly-deadline=${ASSEMBLY_DEADLINE_MILLIS}ms",
            "--display.order.read-timeout=5s",
        )
        try {
            val api = Http { DisplayEnv.urlOf(context) }
            val id = insertExhibition(listOf(SectionFixture(listOf(1))))
            orderStub.holdFirstLookup = CountDownLatch(1)

            val startedAt = System.nanoTime()
            val slow = api.get("/api/v1/display/exhibitions/$id")
            val elapsed = Duration.ofNanos(System.nanoTime() - startedAt)
            orderStub.holdFirstLookup?.countDown()

            slow.status shouldBe 503
            slow.map["code"] shouldBe "EXHIBITION_UNAVAILABLE"
            elapsed.toMillis() shouldBeInRange ASSEMBLY_DEADLINE_MILLIS - 100..ASSEMBLY_DEADLINE_MILLIS + 1_500
            eventually { api.get("/api/v1/display/exhibitions/$id").status shouldBe 200 }
        } finally {
            DisplayEnv.stopApp(context)
        }
    }

    @Test
    fun `조립 기한이 지난 뒤 첫 청크가 늦게 끝나면 다음 청크로 order를 부르지 않고 만료로 센다`() {
        orderStub.product(1)
        val context = DisplayEnv.startApp(
            TestClock,
            DisplayEnv.databaseUrl,
            "--display.cache.assembly-deadline=${ASSEMBLY_DEADLINE_MILLIS}ms",
            "--display.order.read-timeout=5s",
        )
        try {
            val api = Http { DisplayEnv.urlOf(context) }
            val statistics = context.getBean(ViewingStatistics::class.java)
            val id = insertExhibition(listOf(SectionFixture((1L..TWO_CHUNK_PRODUCTS).toList())))
            orderStub.holdFirstLookup = CountDownLatch(1)

            val response = inBackground { api.get("/api/v1/display/exhibitions/$id") }
            eventually { orderStub.lookupRequests.size shouldBe 1 }
            response.get().status shouldBe 503
            orderStub.holdFirstLookup?.countDown()

            eventually { statistics.countOf(ViewingMetric.ASSEMBLIES, "cold", "expired") shouldBe 1 }
            orderStub.lookupRequests.size shouldBe 1
        } finally {
            DisplayEnv.stopApp(context)
        }
    }

    @Test
    fun `연속 실패하면 서킷이 열려 order로 보내지 않고 닫힌 뒤 반열림에서 복구한다`() {
        orderStub.product(1)
        val context = fastFailureApp()
        try {
            val statistics = context.getBean(ViewingStatistics::class.java)
            orderStub.status = 503
            orderStub.errorCode = "PRODUCT_READ_BUSY"
            val ids = (1..CIRCUIT_CALLS).map { insertExhibition(listOf(SectionFixture(listOf(1)))) }
            val api = Http { DisplayEnv.urlOf(context) }

            ids.forEach { id -> api.get("/api/v1/display/exhibitions/$id").status shouldBe 503 }
            val sentWhenOpen = orderStub.lookupRequests.size
            val extra = insertExhibition(listOf(SectionFixture(listOf(1))))
            api.get("/api/v1/display/exhibitions/$extra").status shouldBe 503

            orderStub.lookupRequests.size shouldBe sentWhenOpen
            (statistics.countOf(ViewingMetric.ORDER_LOOKUPS, "circuit_open") >= 1) shouldBe true
            (statistics.countOf(ViewingMetric.ORDER_LOOKUPS, "busy") >= 1) shouldBe true
            orderStub.status = 200
            context
                .getBean(CircuitBreakerRegistry::class.java)
                .circuitBreaker(OrderDisplayProductAdapter.CIRCUIT_BREAKER)
                .transitionToHalfOpenState()
            eventually { api.get("/api/v1/display/exhibitions/$extra").status shouldBe 200 }
        } finally {
            DisplayEnv.stopApp(context)
        }
    }

    private fun fastFailureApp(): ServletWebServerApplicationContext {
        return DisplayEnv.startApp(
            TestClock,
            DisplayEnv.databaseUrl,
            "--display.cache.failure-pause=1ms",
            "--display.cache.attempt-gap=1ms",
        )
    }

    companion object {
        private const val SLOW_MILLIS = 1_500L
        private const val ASSEMBLY_DEADLINE_MILLIS = 300L
        private const val CIRCUIT_CALLS = 6
        private const val TWO_CHUNK_PRODUCTS = 101L
    }
}
