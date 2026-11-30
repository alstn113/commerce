package com.commerce.display.exhibition.application

import com.commerce.display.DisplayEnv
import com.commerce.display.DisplayIntegrationTest
import com.commerce.display.SectionFixture
import com.commerce.display.viewing.infra.cache.LocalExhibitionSnapshotCache
import com.commerce.display.viewing.infra.redis.ExhibitionRedisKeys
import com.commerce.support.Http
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.data.redis.core.StringRedisTemplate

class PublishSnapshotSizeIT : DisplayIntegrationTest() {
    @Test
    fun `게시할 본문이 크기 한도를 넘으면 공개를 409로 거절하고 지면과 저장소에 아무것도 남기지 않는다`() {
        (1L..PRODUCTS).forEach { productId -> orderStub.product(productId) }
        val id = insertExhibition(listOf(SectionFixture((1L..PRODUCTS).toList())), status = "DRAFT", version = 2)
        val smallLimitServer = DisplayEnv.startApp(
            TestClock,
            DisplayEnv.databaseUrl,
            "--display.cache.max-body-bytes=200",
        )
        try {
            val tooLarge = Http { DisplayEnv.urlOf(smallLimitServer) }
                .asAdmin()
                .post("/api/v1/display/admin/exhibitions/$id/publish", mapOf("expectedVersion" to 2))

            tooLarge.status shouldBe 409
            tooLarge.map["code"] shouldBe "EXHIBITION_NOT_PUBLISHABLE"
            pageRow(id) shouldBe mapOf("status" to "DRAFT", "version" to 2L, "floor" to 1L)
            bean(StringRedisTemplate::class.java).hasKey(ExhibitionRedisKeys.snapshot(id)) shouldBe false
            smallLimitServer.getBean(LocalExhibitionSnapshotCache::class.java).find(id) shouldBe null
        } finally {
            DisplayEnv.stopApp(smallLimitServer)
        }

        val published = publish(id, 2)

        published.status shouldBe 200
        bean(StringRedisTemplate::class.java).hasKey(ExhibitionRedisKeys.snapshot(id)) shouldBe true
    }

    companion object {
        private const val PRODUCTS = 3L
    }
}
