package com.commerce.display.exhibition.application

import com.commerce.display.DisplayEnv
import com.commerce.display.DisplayIntegrationTest
import com.commerce.support.HttpResult
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch

class ExhibitionEditRaceIT : DisplayIntegrationTest() {
    @Test
    fun `같은 expectedVersion으로 겹친 두 편집은 하나만 이기고 진 쪽은 409이며 이긴 내용만 남는다`() {
        val id = createDraft()

        val results = holdingPageLock(id) {
            val first = async { replace(id, 1, listOf(sectionBody(listOf(1)))) }
            val second = async { replace(id, 1, listOf(sectionBody(listOf(2)))) }
            eventually { blockedRequests() shouldBe 2 }
            listOf(first, second)
        }.map { future -> future.get() }

        results.map { response -> response.status }.sorted() shouldBe listOf(200, 409)
        results.single { response -> response.status == 409 }.map["code"] shouldBe "EXHIBITION_VERSION_CONFLICT"
        pageRow(id)["version"] shouldBe 2L
        val winnerProduct = if (results[0].status == 200) 1 else 2
        val sections = adminApi.get("/api/v1/display/admin/exhibitions/$id").map["sections"] as List<*>
        (sections.single() as Map<*, *>)["productIds"] shouldBe listOf(winnerProduct)
    }

    @Test
    fun `공개 검사 중에 철회가 끼면 공개는 409로 지고 지면은 공개되지 않는다`() {
        orderStub.product(1)
        val draft = createDraft()
        replace(draft, 1, listOf(sectionBody(listOf(1))))
        val suspended = createDraft()
        replace(suspended, 1, listOf(sectionBody(listOf(1))))
        publish(suspended, 2)
        withdraw(suspended)

        val onDraft = publishWhile(draft, expectedVersion = 2) { withdraw(draft) }
        val onSuspended = publishWhile(suspended, expectedVersion = 4) { withdraw(suspended) }

        onDraft.status shouldBe 409
        onSuspended.status shouldBe 409
        pageRow(draft)["status"] shouldBe "DRAFT"
        pageRow(suspended)["status"] shouldBe "SUSPENDED"
    }

    @Test
    fun `공개 검사 중에 편집이 끼면 공개는 409 VERSION_CONFLICT이고 편집한 내용이 남는다`() {
        orderStub.product(1)
        orderStub.product(2)
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(listOf(1))))

        val published = publishWhile(id, expectedVersion = 2) { replace(id, 2, listOf(sectionBody(listOf(2)))) }

        published.status shouldBe 409
        published.map["code"] shouldBe "EXHIBITION_VERSION_CONFLICT"
        pageRow(id) shouldBe mapOf("status" to "DRAFT", "version" to 3L, "floor" to 3L)
    }

    @Test
    fun `공개 검사 중에 삭제가 이기면 공개는 404다`() {
        orderStub.product(1)
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(listOf(1))))

        val published = publishWhile(id, expectedVersion = 2) {
            adminApi.delete("/api/v1/display/admin/exhibitions/$id?expectedVersion=2")
        }

        published.status shouldBe 404
        displayDatabase.sql("SELECT COUNT(*) FROM display_pages").query(Int::class.java).single() shouldBe 0
    }

    @Test
    fun `같은 버전을 동시에 공개하면 하나만 이긴다`() {
        orderStub.product(1)
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(listOf(1))))
        orderStub.gate = CountDownLatch(1)

        val first = async { publish(id, 2) }
        val second = async { publish(id, 2) }
        eventually { orderStub.lookupRequests.size shouldBe 1 }
        orderStub.gate?.countDown()
        val results = listOf(first.get(), second.get())

        results.map { response -> response.status }.sorted() shouldBe listOf(200, 409)
        pageRow(id) shouldBe mapOf("status" to "PUBLISHED", "version" to 3L, "floor" to 3L)
    }

    @Test
    fun `공개 중인 지면의 편집과 철회가 겹쳐도 마지막은 비공개이고 floor는 버전을 넘지 않는다`() {
        orderStub.product(1)
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(listOf(1, 2))))
        publish(id, 2)

        holdingPageLock(id) {
            val edit = async { replace(id, 3, listOf(sectionBody(listOf(1)))) }
            val suspend = async { withdraw(id) }
            eventually { blockedRequests() shouldBe 2 }
            listOf(edit, suspend)
        }.forEach { future -> future.get() }

        val page = pageRow(id)
        page["status"] shouldBe "SUSPENDED"
        ((page["floor"] as Long) <= (page["version"] as Long)) shouldBe true
    }

    private fun publishWhile(exhibitionId: Long, expectedVersion: Long, interference: () -> HttpResult): HttpResult {
        orderStub.gate = CountDownLatch(1)
        orderStub.lookupRequests.clear()
        val publishing = async { publish(exhibitionId, expectedVersion) }
        eventually { orderStub.lookupRequests.size shouldBe 1 }
        interference()
        orderStub.gate?.countDown()
        return publishing.get()
    }

    private fun holdingPageLock(
        exhibitionId: Long,
        block: () -> List<CompletableFuture<HttpResult>>,
    ): List<CompletableFuture<HttpResult>> {
        val connection = DriverManager.getConnection(DisplayEnv.databaseUrl, "root", "root")
        try {
            connection.autoCommit = false
            lockPage(connection, exhibitionId)
            val futures = block()
            connection.commit()
            return futures
        } finally {
            connection.close()
        }
    }

    private fun lockPage(connection: Connection, exhibitionId: Long) {
        connection.prepareStatement("SELECT id FROM display_pages WHERE id = ? FOR UPDATE").use { statement ->
            statement.setLong(1, exhibitionId)
            statement.executeQuery().use { resultSet -> check(resultSet.next()) }
        }
    }

    private fun blockedRequests(): Int {
        return displayDatabase
            .sql(
                """
                SELECT COUNT(DISTINCT waits.REQUESTING_ENGINE_LOCK_ID)
                FROM performance_schema.data_lock_waits waits
                JOIN performance_schema.data_locks locks ON locks.ENGINE_LOCK_ID = waits.REQUESTING_ENGINE_LOCK_ID
                WHERE locks.OBJECT_NAME = 'display_pages'
                """.trimIndent(),
            ).query(Int::class.java)
            .single()
    }

    private fun async(call: () -> HttpResult): CompletableFuture<HttpResult> {
        return CompletableFuture.supplyAsync { call() }
    }
}
