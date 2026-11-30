package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.application.dto.PopularProductsQuery
import com.daon.commerce.catalog.ranking.application.dto.RefreshPopularSnapshotResult
import com.daon.commerce.catalog.ranking.application.exception.PopularUnavailableException
import com.daon.commerce.system.support.AbstractRankingTest
import com.daon.commerce.system.support.CatalogEnv
import com.daon.commerce.system.support.TestClock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class PopularSnapshotRedisOutageIT : AbstractRankingTest() {
    private val query = PopularProductsQuery(limit = 20)

    @Test
    fun `Redis가 끊기면 로컬 TTL이 지나도 서빙 상한까지 마지막 정상 스냅샷을 주고 상한이 지나면 거절한다`() {
        publishSnapshot()
        getPopularProductsService(query).items.map { item -> item.productId } shouldBe listOf(101L, 102L)
        val redis = CatalogEnv.rankingRedis
        redis.dockerClient.pauseContainerCmd(redis.containerId).exec()
        try {
            clearLocalCache()
            val fresh = getPopularProductsService(query)
            fresh.items.map { item -> item.productId } shouldBe listOf(101L, 102L)
            fresh.stale shouldBe false

            TestClock.advance(SOFT_EXPIRED)
            clearLocalCache()
            val stale = getPopularProductsService(query)
            stale.items.map { item -> item.productId } shouldBe listOf(101L, 102L)
            stale.stale shouldBe true

            TestClock.advance(HARD_EXPIRED)
            clearLocalCache()
            shouldThrow<PopularUnavailableException> { getPopularProductsService(query) }
        } finally {
            redis.dockerClient.unpauseContainerCmd(redis.containerId).exec()
        }
    }

    private fun publishSnapshot() {
        orderStub.product(101)
        orderStub.product(102)
        markReady()
        apply(items = listOf(101L to 5L, 102L to 3L))
        refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.REFRESHED
        clearLocalCache()
    }

    companion object {
        private val SOFT_EXPIRED = Duration.ofSeconds(11)
        private val HARD_EXPIRED = Duration.ofSeconds(60)
    }
}
