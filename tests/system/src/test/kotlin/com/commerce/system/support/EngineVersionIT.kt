package com.commerce.system.support

import com.commerce.support.Containers
import com.commerce.support.Http
import com.commerce.support.Images
import com.commerce.support.valkeyCli
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class EngineVersionIT {
    @Test
    fun `쿠폰·랭킹·전시 Redis는 images_properties에 고정한 Valkey 버전으로 떠서 PING에 답한다`() {
        val expected = "valkey_version:${Images.versionOf(Images.valkey)}"
        val ranking = Containers.valkeyWithMemoryLimit(RANKING_MAX_MEMORY, "noeviction")
        val display = Containers.valkeyWithMemoryLimit(DISPLAY_MAX_MEMORY, "allkeys-lru")
        ranking.start()
        display.start()
        try {
            listOf(Containers.valkey, ranking, display).forEach { valkey ->
                valkey.valkeyCli("PING").trim() shouldBe "PONG"
                valkey
                    .valkeyCli("INFO", "server")
                    .lines()
                    .map { line -> line.trim() }
                    .single { line -> line.startsWith("valkey_version:") } shouldBe expected
            }
        } finally {
            ranking.stop()
            display.stop()
        }
    }

    @Test
    fun `OpenSearch는 images_properties에 고정한 버전으로 뜬다`() {
        val response = Http { Containers.openSearchUrl }.get("/")

        response.status shouldBe 200
        (response.map["version"] as Map<*, *>)["number"] shouldBe Images.versionOf(Images.openSearch)
    }

    companion object {
        private const val RANKING_MAX_MEMORY = "256mb"
        private const val DISPLAY_MAX_MEMORY = "64mb"
    }
}
