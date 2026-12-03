package com.commerce.catalog.common.infra

import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.support.Containers
import com.commerce.support.valkeyCli
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class RankingRedisEnvIT {
    @Test
    fun `랭킹 Redis는 쿠폰 Redis와 다른 인스턴스이고 메모리 상한과 noeviction을 가진다`() {
        CatalogIntegrationTest.rankingRedis.containerId shouldNotBe Containers.valkey.containerId
        configOf("maxmemory-policy") shouldBe "noeviction"
        configOf("maxmemory") shouldBe "268435456"
    }

    private fun configOf(name: String): String {
        return CatalogIntegrationTest.rankingRedis
            .valkeyCli("CONFIG", "GET", name)
            .lines()[1]
    }
}
