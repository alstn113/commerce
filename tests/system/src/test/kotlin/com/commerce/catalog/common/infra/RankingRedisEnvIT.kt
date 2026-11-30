package com.commerce.catalog.common.infra

import com.commerce.system.support.CatalogEnv
import com.commerce.system.support.Env
import com.commerce.system.support.valkeyCli
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class RankingRedisEnvIT {
    @Test
    fun `랭킹 Redis는 쿠폰 Redis와 다른 인스턴스이고 메모리 상한과 noeviction을 가진다`() {
        CatalogEnv.rankingRedis.containerId shouldNotBe Env.redis.containerId
        configOf("maxmemory-policy") shouldBe "noeviction"
        configOf("maxmemory") shouldBe "268435456"
    }

    private fun configOf(name: String): String {
        return CatalogEnv.rankingRedis
            .valkeyCli("CONFIG", "GET", name)
            .lines()[1]
    }
}
