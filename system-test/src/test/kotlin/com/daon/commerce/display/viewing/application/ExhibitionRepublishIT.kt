package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.viewing.infra.redis.ExhibitionRedisKeys
import com.daon.commerce.system.support.AbstractDisplayTest
import com.daon.commerce.system.support.DisplayEnv
import com.daon.commerce.system.support.SectionFixture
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
        orderStub.holdFirstLookup = CountDownLatch(1)

        val slowFill = inBackground { displayApi.get("/display/exhibitions/$id") }
        eventually { orderStub.lookupRequests.size shouldBe 1 }
        operator.post("/display/admin/exhibitions/$id/withdraw").map["version"] shouldBe 8
        operator
            .put(
                "/display/admin/exhibitions/$id",
                mapOf(
                    "expectedVersion" to 8,
                    "title" to "겨울 맞이 기획전",
                    "startAt" to PAGE_START_TEXT,
                    "endAt" to PAGE_END_TEXT,
                    "sections" to listOf(sectionBody(listOf(1))),
                ),
            ).map["version"] shouldBe 9
        operator
            .post("/display/admin/exhibitions/$id/publish", mapOf("expectedVersion" to 9))
            .map["version"] shouldBe 10
        bean(StringRedisTemplate::class.java).delete(ExhibitionRedisKeys.snapshot(id))
        awaitElapsed(Duration.ofMillis(400))
        orderStub.holdFirstLookup?.countDown()

        val lateV7 = slowFill.get()

        lateV7.status shouldBe 503
        bean(StringRedisTemplate::class.java)
            .opsForHash<String, String>()
            .get(ExhibitionRedisKeys.snapshot(id), "version") shouldBe "7"
        val onFirst = displayApi.get("/display/exhibitions/$id")
        val onSecond = secondDisplayApi.get("/display/exhibitions/$id")
        listOf(onFirst, onSecond).forEach { response ->
            response.status shouldBe 200
            response.map["version"] shouldBe 10
            productIdsOf(response.map) shouldBe listOf(1)
        }
    }

    @Test
    fun `서버 둘 모두 철회 뒤에는 머리 확인이 갱신되는 즉시 404를 낸다`() {
        orderStub.product(1)
        val id = insertExhibition(listOf(SectionFixture(listOf(1))), version = 3)
        DisplayEnv.secondApp
        displayApi.get("/display/exhibitions/$id").status shouldBe 200
        secondDisplayApi.get("/display/exhibitions/$id").status shouldBe 200

        secondDisplayApi.asAdmin().post("/display/admin/exhibitions/$id/withdraw").status shouldBe 200

        eventually {
            displayApi.get("/display/exhibitions/$id").status shouldBe 404
            secondDisplayApi.get("/display/exhibitions/$id").status shouldBe 404
        }
    }

    private fun productIdsOf(body: Map<String, Any?>): List<Any?> {
        val sections = body["sections"] as List<*>
        return sections.flatMap { section ->
            ((section as Map<*, *>)["items"] as List<*>).map { item -> (item as Map<*, *>)["productId"] }
        }
    }
}
