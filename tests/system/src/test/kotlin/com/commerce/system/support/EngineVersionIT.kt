package com.commerce.system.support

import com.commerce.support.Containers
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class EngineVersionIT {
    @Test
    fun `쿠폰·랭킹·전시 Redis는 images_properties에 고정한 Valkey 버전으로 떠서 PING에 답한다`() {
        val expected = "valkey_version:${Images.versionOf(Images.valkey)}"

        listOf(Env.redis, CatalogEnv.rankingRedis, DisplayEnv.redis).forEach { valkey ->
            valkey.valkeyCli("PING").trim() shouldBe "PONG"
            valkey
                .valkeyCli("INFO", "server")
                .lines()
                .map { line -> line.trim() }
                .single { line -> line.startsWith("valkey_version:") } shouldBe expected
        }
    }

    @Test
    fun `OpenSearch는 images_properties에 고정한 버전으로 뜬다`() {
        val response = Http { Containers.openSearchUrl }.get("/")

        response.status shouldBe 200
        (response.map["version"] as Map<*, *>)["number"] shouldBe Images.versionOf(Images.openSearch)
    }
}
