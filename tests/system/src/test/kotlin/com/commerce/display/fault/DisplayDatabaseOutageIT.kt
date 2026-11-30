package com.commerce.display.fault

import com.commerce.system.support.DataCleaner
import com.commerce.system.support.DisplayEnv
import com.commerce.system.support.DisplayFaultEnv
import com.commerce.system.support.DisplayFixtures
import com.commerce.system.support.Http
import com.commerce.system.support.HttpResult
import com.commerce.system.support.SectionFixture
import com.commerce.system.support.TestClock
import com.commerce.system.support.pollAssertion
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

class DisplayDatabaseOutageIT {
    private val api = Http { DisplayFaultEnv.url }

    @BeforeEach
    fun prepare() {
        DisplayFaultEnv.app
        DataCleaner.clean(DisplayFaultEnv.database)
        DisplayFaultEnv.resetCaches()
        DisplayEnv.flushRedis()
        DisplayEnv.orderStub.reset()
        TestClock.reset()
        DisplayEnv.orderStub.product(1)
    }

    @AfterEach
    fun resume() {
        DisplayFaultEnv.resumeDatabase()
    }

    @Test
    fun `DB가 멈추면 철회 직후라도 머리 확인이 lease를 넘은 뒤에는 200이 없고 복구되면 404다`() {
        val id = insertPublished()
        api.get("/api/v1/display/exhibitions/$id").status shouldBe 200
        api.asAdmin().post("/api/v1/display/admin/exhibitions/$id/withdraw").status shouldBe 200

        DisplayFaultEnv.pauseDatabase()
        val pausedAt = System.nanoTime()
        val firstFailure = firstNon200("/api/v1/display/exhibitions/$id", LEASE_WITH_MARGIN)
        val elapsed = Duration.ofNanos(System.nanoTime() - pausedAt)

        firstFailure.status shouldBe 503
        firstFailure.map["code"] shouldBe "EXHIBITION_UNAVAILABLE"
        (elapsed <= LEASE_WITH_MARGIN) shouldBe true
        repeat(AFTER_LEASE_POLLS) { api.get("/api/v1/display/exhibitions/$id").status shouldBe 503 }

        DisplayFaultEnv.resumeDatabase()

        pollAssertion(Duration.ofSeconds(EVENTUAL_SECONDS)) {
            api.get("/api/v1/display/exhibitions/$id").status shouldBe
                404
        }
    }

    @Test
    fun `404였던 지면도 머리를 확인하지 못한 채 lease를 넘으면 503이고 복구되면 다시 404다`() {
        val draft = DisplayFixtures.insertExhibition(
            DisplayFaultEnv.database,
            listOf(SectionFixture(listOf(1))),
            status = "DRAFT",
        )
        api.get("/api/v1/display/exhibitions/$draft").status shouldBe 404

        DisplayFaultEnv.pauseDatabase()
        pollAssertion(Duration.ofSeconds(EVENTUAL_SECONDS)) {
            api.get("/api/v1/display/exhibitions/$draft").status shouldBe 503
        }
        DisplayFaultEnv.resumeDatabase()

        pollAssertion(Duration.ofSeconds(EVENTUAL_SECONDS)) {
            api.get("/api/v1/display/exhibitions/$draft").status shouldBe 404
        }
    }

    @Test
    fun `머리 확인이 lease 안이면 DB가 멈춰도 로컬 카드로 200을 주고 편집과 철회는 503이라 성공으로 오인하지 않는다`() {
        val id = insertPublished()
        api.get("/api/v1/display/exhibitions/$id").status shouldBe 200

        DisplayFaultEnv.pauseDatabase()

        api.get("/api/v1/display/exhibitions/$id").status shouldBe 200
        val withdraw = api.asAdmin().post("/api/v1/display/admin/exhibitions/$id/withdraw")
        val edit = api.asAdmin().put("/api/v1/display/admin/exhibitions/$id", editBody())
        listOf(withdraw, edit).forEach { response ->
            response.status shouldBe 503
            response.map["code"] shouldBe "EXHIBITION_STORE_UNAVAILABLE"
        }
        DisplayFaultEnv.resumeDatabase()
        api.asAdmin().post("/api/v1/display/admin/exhibitions/$id/withdraw").status shouldBe 200
    }

    private fun insertPublished(): Long {
        return DisplayFixtures.insertExhibition(
            DisplayFaultEnv.database,
            listOf(SectionFixture(listOf(1))),
            version = 3,
        )
    }

    private fun editBody(): Map<String, Any> {
        return mapOf(
            "expectedVersion" to 3,
            "title" to "제목",
            "startAt" to "2026-11-25T00:00:00Z",
            "endAt" to "2036-12-31T00:00:00Z",
            "sections" to emptyList<Any>(),
        )
    }

    private fun firstNon200(path: String, timeout: Duration): HttpResult {
        val deadline = System.nanoTime() + timeout.toNanos()
        var response = api.get(path)
        while (response.status == 200) {
            check(System.nanoTime() <= deadline) { "still 200 after $timeout: ${response.body}" }
            response = api.get(path)
        }
        return response
    }

    companion object {
        private val LEASE_WITH_MARGIN = Duration.ofMillis(4_500)
        private const val AFTER_LEASE_POLLS = 5
        private const val EVENTUAL_SECONDS = 30L
    }
}
