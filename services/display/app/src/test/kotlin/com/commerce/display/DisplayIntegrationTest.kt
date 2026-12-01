package com.commerce.display

import com.commerce.display.viewing.infra.cache.LocalExhibitionSnapshotCache
import com.commerce.display.viewing.infra.head.LocalCachedExhibitionHeadAdapter
import com.commerce.support.ApiContract
import com.commerce.support.DataCleaner
import com.commerce.support.Http
import com.commerce.support.HttpResult
import com.commerce.support.TestClock
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import com.commerce.support.eventually as pollUntil

abstract class DisplayIntegrationTest {
    val displayApi by lazy { Http(contract = ApiContract.of("display")) { DisplayEnv.url } }

    val secondDisplayApi by lazy { Http(contract = ApiContract.of("display")) { DisplayEnv.secondUrl } }

    val displayDatabase by lazy { DisplayEnv.database }

    val orderStub: OrderDisplayStub
        get() {
            return DisplayEnv.orderStub
        }

    @BeforeEach
    fun clean() {
        DisplayEnv.app
        DataCleaner.clean(displayDatabase)
        DisplayEnv.flushRedis()
        orderStub.reset()
        TestClock.reset()
        TestMonotonicClock.skip(Duration.ofMinutes(1))
        DisplayEnv.startedApps.forEach { context ->
            context.getBean(LocalExhibitionSnapshotCache::class.java).clear()
            context.getBean(LocalCachedExhibitionHeadAdapter::class.java).clear()
            context.getBean(CircuitBreakerRegistry::class.java).allCircuitBreakers.forEach { circuitBreaker ->
                circuitBreaker.reset()
            }
        }
    }

    val adminApi by lazy { displayApi.asAdmin() }

    fun createDraft(startAt: String = PAGE_START_TEXT, endAt: String = PAGE_END_TEXT): Long {
        val created = adminApi.post(
            "/api/v1/display/admin/exhibitions",
            mapOf("title" to "겨울 맞이 기획전", "startAt" to startAt, "endAt" to endAt),
        )
        return (created.map["exhibitionId"] as Number).toLong()
    }

    fun sectionBody(
        productIds: List<Long>,
        title: String = "신상품",
        status: String = "PUBLISHED",
        sortOrder: Int = 0,
        startAt: String = PAGE_START_TEXT,
        endAt: String = PAGE_END_TEXT,
    ): Map<String, Any> {
        return mapOf(
            "title" to title,
            "type" to "PRODUCT_LIST",
            "selectionType" to "MANUAL",
            "sortOrder" to sortOrder,
            "status" to status,
            "startAt" to startAt,
            "endAt" to endAt,
            "productIds" to productIds,
        )
    }

    fun replace(
        exhibitionId: Long,
        expectedVersion: Long,
        sections: List<Map<String, Any>>,
        title: String = "겨울 맞이 기획전",
        endAt: String = PAGE_END_TEXT,
    ): HttpResult {
        return adminApi.put(
            "/api/v1/display/admin/exhibitions/$exhibitionId",
            mapOf(
                "expectedVersion" to expectedVersion,
                "title" to title,
                "startAt" to PAGE_START_TEXT,
                "endAt" to endAt,
                "sections" to sections,
            ),
        )
    }

    fun publish(exhibitionId: Long, expectedVersion: Long): HttpResult {
        return adminApi.post(
            "/api/v1/display/admin/exhibitions/$exhibitionId/publish",
            mapOf("expectedVersion" to expectedVersion),
        )
    }

    fun withdraw(exhibitionId: Long): HttpResult {
        return adminApi.post("/api/v1/display/admin/exhibitions/$exhibitionId/withdraw")
    }

    fun pageRow(exhibitionId: Long): Map<String, Any> {
        return displayDatabase
            .sql("SELECT status, content_version, min_serve_version FROM display_pages WHERE id = ?")
            .param(exhibitionId)
            .query { resultSet, _ ->
                mapOf(
                    "status" to resultSet.getString("status"),
                    "version" to resultSet.getLong("content_version"),
                    "floor" to resultSet.getLong("min_serve_version"),
                )
            }.single()
    }

    fun insertExhibition(
        sections: List<SectionFixture>,
        status: String = "PUBLISHED",
        version: Long = 1,
        minServeVersion: Long = 1,
        startAt: Instant = DisplayFixtures.PAGE_START,
        endAt: Instant = DisplayFixtures.PAGE_END,
    ): Long {
        return DisplayFixtures.insertExhibition(
            database = displayDatabase,
            sections = sections,
            status = status,
            version = version,
            minServeVersion = minServeVersion,
            startAt = startAt,
            endAt = endAt,
        )
    }

    fun <T> inBackground(call: () -> T): CompletableFuture<T> {
        return CompletableFuture.supplyAsync { call() }
    }

    fun awaitElapsed(duration: Duration) {
        val deadline = System.nanoTime() + duration.toNanos()
        eventually(timeout = duration.plusSeconds(1)) { (System.nanoTime() >= deadline) shouldBe true }
    }

    fun <T : Any> bean(type: Class<T>): T {
        return DisplayEnv.app.getBean(type)
    }

    fun eventually(timeout: Duration = Duration.ofSeconds(EVENTUAL_TIMEOUT_SECONDS), block: () -> Unit) {
        pollUntil(timeout.toMillis(), POLL_INTERVAL_MILLIS, block)
    }

    companion object {
        const val PAGE_START_TEXT = "2026-11-25T00:00:00Z"
        const val PAGE_END_TEXT = "2036-12-31T00:00:00Z"
        private const val EVENTUAL_TIMEOUT_SECONDS = 20L
        private const val POLL_INTERVAL_MILLIS = 20L
    }
}
