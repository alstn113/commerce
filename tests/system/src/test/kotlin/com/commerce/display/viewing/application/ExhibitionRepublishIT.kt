package com.commerce.display.viewing.application

import com.commerce.display.viewing.infra.cache.LocalExhibitionSnapshotCache
import com.commerce.display.viewing.infra.redis.ExhibitionRedisKeys
import com.commerce.system.support.AbstractDisplayTest
import com.commerce.system.support.DisplayEnv
import com.commerce.system.support.Env
import com.commerce.system.support.Http
import com.commerce.system.support.SectionFixture
import com.commerce.system.support.TestClock
import com.commerce.system.support.TestMonotonicClock
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.data.redis.core.StringRedisTemplate
import java.time.Duration
import java.util.concurrent.CountDownLatch

class ExhibitionRepublishIT : AbstractDisplayTest() {
    @Test
    fun `서버 둘에서 느린 v7 채움 중 철회와 구좌 제거 재공개가 끼고 Redis 키가 사라진 뒤 v7이 돌아와도 v7은 나가지 않는다`() {
        orderStub.product(1)
        orderStub.product(2)
        val id = insertExhibition(listOf(SectionFixture(listOf(1, 2))), version = 7)
        DisplayEnv.secondApp
        val operator = secondDisplayApi.asAdmin()
        val fillServer = DisplayEnv.startApp(
            TestClock,
            Env.url("display_db"),
            "--display.order.read-timeout=$HELD_ORDER_READ_TIMEOUT",
        )
        try {
            val fillApi = Http { DisplayEnv.urlOf(fillServer) }
            orderStub.holdFirstLookup = CountDownLatch(1)

            val slowFill = inBackground { fillApi.get("/api/v1/display/exhibitions/$id") }
            eventually { orderStub.lookupRequests.size shouldBe 1 }
            operator.post("/api/v1/display/admin/exhibitions/$id/withdraw").map["version"] shouldBe 8
            operator
                .put(
                    "/api/v1/display/admin/exhibitions/$id",
                    mapOf(
                        "expectedVersion" to 8,
                        "title" to "겨울 맞이 기획전",
                        "startAt" to PAGE_START_TEXT,
                        "endAt" to PAGE_END_TEXT,
                        "sections" to listOf(sectionBody(listOf(1))),
                    ),
                ).map["version"] shouldBe 9
            operator
                .post("/api/v1/display/admin/exhibitions/$id/publish", mapOf("expectedVersion" to 9))
                .map["version"] shouldBe 10
            bean(StringRedisTemplate::class.java).delete(ExhibitionRedisKeys.snapshot(id))
            TestMonotonicClock.skip(HEAD_EXPIRY_SKIP)
            orderStub.holdFirstLookup?.countDown()

            val lateV7 = slowFill.get()

            withClue("늦은 v7이 Redis에 저장되기 전에 조립이 끝났습니다(order 읽기 제한에 걸렸을 수 있음)") {
                bean(StringRedisTemplate::class.java)
                    .opsForHash<String, String>()
                    .get(ExhibitionRedisKeys.snapshot(id), "version") shouldBe "7"
            }
            lateV7.status shouldBe 503
            val onFirst = fillApi.get("/api/v1/display/exhibitions/$id")
            val onSecond = secondDisplayApi.get("/api/v1/display/exhibitions/$id")
            listOf(onFirst, onSecond).forEach { response ->
                response.status shouldBe 200
                response.map["version"] shouldBe 10
                productIdsOf(response.map) shouldBe listOf(1)
            }
        } finally {
            orderStub.holdFirstLookup?.countDown()
            DisplayEnv.stopApp(fillServer)
        }
    }

    @Test
    fun `낡은 v7 머리를 쥔 서버가 Redis의 새 v10 카드를 받아도 예약 시각 전에는 404이고 시각이 되면 200이다`() {
        orderStub.product(1)
        val id = insertExhibition(listOf(SectionFixture(listOf(1))), version = 7)
        val staleHeadServer = DisplayEnv.startApp(
            TestClock,
            Env.url("display_db"),
            "--display.head.refresh-after=30s",
            "--display.head.expire-after=31s",
            "--display.head.lease=60s",
        )
        try {
            val staleHeadApi = Http { DisplayEnv.urlOf(staleHeadServer) }
            staleHeadApi.get("/api/v1/display/exhibitions/$id").status shouldBe 200
            adminApi.post("/api/v1/display/admin/exhibitions/$id/withdraw").map["version"] shouldBe 8
            adminApi
                .put(
                    "/api/v1/display/admin/exhibitions/$id",
                    mapOf(
                        "expectedVersion" to 8,
                        "title" to "예약 공개 기획전",
                        "startAt" to SCHEDULED_START_TEXT,
                        "endAt" to PAGE_END_TEXT,
                        "sections" to listOf(sectionBody(listOf(1), startAt = SCHEDULED_START_TEXT)),
                    ),
                ).map["version"] shouldBe 9
            publish(id, 9).map["version"] shouldBe 10
            staleHeadServer.getBean(LocalExhibitionSnapshotCache::class.java).clear()

            val beforeStart = staleHeadApi.get("/api/v1/display/exhibitions/$id")
            TestClock.advance(Duration.ofDays(SCHEDULED_AFTER_DAYS))
            val afterStart = staleHeadApi.get("/api/v1/display/exhibitions/$id")

            beforeStart.status shouldBe 404
            afterStart.status shouldBe 200
            afterStart.map["version"] shouldBe 10
            afterStart.map["title"] shouldBe "예약 공개 기획전"
        } finally {
            DisplayEnv.stopApp(staleHeadServer)
        }
    }

    @Test
    fun `서버 둘 모두 철회 뒤에는 머리 확인이 갱신되는 즉시 404를 낸다`() {
        orderStub.product(1)
        val id = insertExhibition(listOf(SectionFixture(listOf(1))), version = 3)
        DisplayEnv.secondApp
        displayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 200
        secondDisplayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 200

        secondDisplayApi.asAdmin().post("/api/v1/display/admin/exhibitions/$id/withdraw").status shouldBe 200

        eventually {
            displayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 404
            secondDisplayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 404
        }
    }

    private fun productIdsOf(body: Map<String, Any?>): List<Any?> {
        val sections = body["sections"] as List<*>
        return sections.flatMap { section ->
            ((section as Map<*, *>)["items"] as List<*>).map { item -> (item as Map<*, *>)["productId"] }
        }
    }

    companion object {
        private const val SCHEDULED_START_TEXT = "2026-12-05T00:00:00Z"
        private const val HELD_ORDER_READ_TIMEOUT = "30s"
        private val HEAD_EXPIRY_SKIP: Duration = Duration.ofMillis(400)
        private const val SCHEDULED_AFTER_DAYS = 10L
    }
}
