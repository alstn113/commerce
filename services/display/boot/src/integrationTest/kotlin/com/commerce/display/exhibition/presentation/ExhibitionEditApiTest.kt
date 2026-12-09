package com.commerce.display.exhibition.presentation

import com.commerce.display.DisplayIntegrationTest
import com.commerce.support.Http
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ExhibitionEditApiTest : DisplayIntegrationTest() {
    @Test
    fun `통째 교체는 구좌와 상품을 순서대로 저장하고 버전을 올린다`() {
        val id = createDraft()

        val replaced = replace(
            id,
            expectedVersion = 1,
            sections = listOf(
                sectionBody(listOf(3, 1, 2), title = "두 번째", sortOrder = 5),
                sectionBody(listOf(9), title = "첫 번째", sortOrder = 1),
                sectionBody(emptyList(), title = "빈 구좌", sortOrder = 7),
            ),
        )

        replaced.status shouldBe 200
        replaced.map["version"] shouldBe 2
        val read = adminApi.get("/api/v1/display/admin/exhibitions/$id")
        val sections = read.map["sections"] as List<*>
        sections.map { section -> (section as Map<*, *>)["title"] } shouldBe listOf("첫 번째", "두 번째", "빈 구좌")
        sections.map { section -> (section as Map<*, *>)["productIds"] } shouldBe
            listOf(listOf(9), listOf(3, 1, 2), emptyList<Int>())
        read.map["version"] shouldBe 2
    }

    @Test
    fun `빈 편성으로 바꿔도 지면 머리는 남고 구좌 없이 읽힌다`() {
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(listOf(1, 2))))

        val replaced = replace(id, 2, emptyList())

        replaced.status shouldBe 200
        val read = adminApi.get("/api/v1/display/admin/exhibitions/$id")
        (read.map["sections"] as List<*>).shouldBeEmpty()
        displayDatabase.sql("SELECT COUNT(*) FROM exhibition_section_products").query(Int::class.java).single() shouldBe
            0
        displayDatabase.sql("SELECT COUNT(*) FROM exhibition_sections").query(Int::class.java).single() shouldBe 0
    }

    @Test
    fun `expectedVersion이 다르면 409이고 내용은 그대로다`() {
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(listOf(1))))

        val stale = replace(id, 1, listOf(sectionBody(listOf(2))))

        stale.status shouldBe 409
        stale.map["code"] shouldBe "EXHIBITION_VERSION_CONFLICT"
        val sections = adminApi.get("/api/v1/display/admin/exhibitions/$id").map["sections"] as List<*>
        (sections.single() as Map<*, *>)["productIds"] shouldBe listOf(1)
    }

    @Test
    fun `노출을 줄일 때만 min_serve_version이 새 버전으로 오른다`() {
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(listOf(1, 2))))

        replace(id, 2, listOf(sectionBody(listOf(1, 2, 3), title = "제목 바꿈")))
        pageRow(id)["floor"] shouldBe 1L

        replace(id, 3, listOf(sectionBody(listOf(1, 3))))
        pageRow(id)["floor"] shouldBe 4L

        replace(id, 4, listOf(sectionBody(listOf(1, 3, 5))))
        pageRow(id)["floor"] shouldBe 4L
        pageRow(id)["version"] shouldBe 5L
    }

    @Test
    fun `한도와 창을 어기거나 필수 값이 빠진 교체는 400이다`() {
        val id = createDraft()
        val tooManySections = (0..12).map { index -> sectionBody(listOf(index + 1L), sortOrder = index) }
        val tooManyProducts = listOf(sectionBody((1L..51L).toList()))
        val tooManyInPage = (0..4).map { index ->
            sectionBody(((index * 50 + 1L)..(index * 50L + 50L)).toList(), sortOrder = index)
        }
        val outsideWindow = listOf(sectionBody(listOf(1), endAt = "2037-01-01T00:00:00Z"))
        val duplicated = listOf(sectionBody(listOf(1, 1)))

        listOf(tooManySections, tooManyProducts, tooManyInPage, outsideWindow, duplicated).forEach { sections ->
            val response = replace(id, 1, sections)
            response.status shouldBe 400
            response.map["code"] shouldBe "INVALID_EXHIBITION"
        }
        adminApi.put("/api/v1/display/admin/exhibitions/$id", mapOf("title" to "제목")).status shouldBe 400
        pageRow(id)["version"] shouldBe 1L
    }

    @Test
    fun `없는 지면의 교체·공개·철회·삭제는 404다`() {
        replace(999, 1, emptyList()).status shouldBe 404
        publish(999, 1).status shouldBe 404
        withdraw(999).status shouldBe 404
        adminApi.delete("/api/v1/display/admin/exhibitions/999?expectedVersion=1").status shouldBe 404
    }

    @Test
    fun `공개는 order로 카드를 확인한 뒤 새 버전으로 올리고 검사한 값을 그대로 게시한다`() {
        orderStub.product(1)
        orderStub.product(2, status = "SUSPENDED")
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(listOf(1, 2))))

        val published = publish(id, 2)

        published.status shouldBe 200
        published.map["version"] shouldBe 3
        pageRow(id) shouldBe mapOf("status" to "PUBLISHED", "version" to 3L, "floor" to 3L)
        orderStub.lookupRequests.size shouldBe 1
        publish(id, 3).status shouldBe 409
    }

    @Test
    fun `확인한 카드가 0장이면 409 NOT_PUBLISHABLE이고 order가 죽어 있으면 503이다`() {
        orderStub.product(1, status = "SUSPENDED")
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(listOf(1))))

        val noCards = publish(id, 2)
        noCards.status shouldBe 409
        noCards.map["code"] shouldBe "EXHIBITION_NOT_PUBLISHABLE"

        orderStub.status = 503
        orderStub.errorCode = "PRODUCT_READ_BUSY"
        val unavailable = publish(id, 2)
        unavailable.status shouldBe 503
        unavailable.map["code"] shouldBe "EXHIBITION_PRODUCTS_UNAVAILABLE"
        pageRow(id)["status"] shouldBe "DRAFT"
    }

    @Test
    fun `종료 시각이 지난 지면은 공개할 수 없다`() {
        orderStub.product(1)
        val id = createDraft(startAt = "2026-11-01T00:00:00Z", endAt = "2026-11-20T00:00:00Z")
        adminApi
            .put(
                "/api/v1/display/admin/exhibitions/$id",
                mapOf(
                    "expectedVersion" to 1,
                    "title" to "지난 기획전",
                    "startAt" to "2026-11-01T00:00:00Z",
                    "endAt" to "2026-11-20T00:00:00Z",
                    "sections" to listOf(
                        sectionBody(listOf(1), startAt = "2026-11-01T00:00:00Z", endAt = "2026-11-20T00:00:00Z"),
                    ),
                ),
            ).status shouldBe 200

        val response = publish(id, 2)

        response.status shouldBe 409
        response.map["code"] shouldBe "EXHIBITION_NOT_PUBLISHABLE"
    }

    @Test
    fun `서비스 시계로는 아직 열려 있어도 DB 시각으로 이미 끝난 지면은 공개 커밋이 0행이라 409이고 공개되지 않는다`() {
        orderStub.product(1)
        val endedInDatabaseTime = "2026-11-26T04:00:00Z"
        val id = createDraft(endAt = endedInDatabaseTime)
        replace(id, 1, listOf(sectionBody(listOf(1), endAt = endedInDatabaseTime)), endAt = endedInDatabaseTime)

        val response = publish(id, 2)

        response.status shouldBe 409
        response.map["code"] shouldBe "EXHIBITION_NOT_PUBLISHABLE"
        pageRow(id) shouldBe mapOf("status" to "DRAFT", "version" to 2L, "floor" to 1L)
    }

    @Test
    fun `철회는 공개 중이면 SUSPENDED로 버전을 올리고 초안은 초안으로 두며 몇 번을 눌러도 비공개다`() {
        orderStub.product(1)
        val published = createDraft()
        replace(published, 1, listOf(sectionBody(listOf(1))))
        publish(published, 2)
        val draft = createDraft()

        val first = withdraw(published)
        val second = withdraw(published)
        val onDraft = withdraw(draft)

        first.status shouldBe 200
        first.map["version"] shouldBe 4
        second.map["version"] shouldBe 5
        pageRow(published)["status"] shouldBe "SUSPENDED"
        onDraft.map["version"] shouldBe 2
        pageRow(draft)["status"] shouldBe "DRAFT"
        pageRow(published)["floor"] shouldBe 3L
    }

    @Test
    fun `철회한 지면을 다시 공개하면 새 버전이 floor가 된다`() {
        orderStub.product(1)
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(listOf(1))))
        publish(id, 2)
        withdraw(id)

        val republished = publish(id, 4)

        republished.map["version"] shouldBe 5
        pageRow(id) shouldBe mapOf("status" to "PUBLISHED", "version" to 5L, "floor" to 5L)
    }

    @Test
    fun `삭제는 초안이고 버전이 맞을 때만 하며 구좌와 상품도 함께 지운다`() {
        orderStub.product(1)
        val draft = createDraft()
        replace(draft, 1, listOf(sectionBody(listOf(1, 2))))
        val published = createDraft()
        replace(published, 1, listOf(sectionBody(listOf(1))))
        publish(published, 2)

        adminApi.delete("/api/v1/display/admin/exhibitions/$draft?expectedVersion=1").let { response ->
            response.status shouldBe 409
            response.map["code"] shouldBe "EXHIBITION_NOT_DELETABLE"
        }
        adminApi.delete("/api/v1/display/admin/exhibitions/$published?expectedVersion=3").status shouldBe 409
        adminApi.delete("/api/v1/display/admin/exhibitions/$draft").status shouldBe 400
        adminApi.delete("/api/v1/display/admin/exhibitions/$draft?expectedVersion=2").status shouldBe 204

        adminApi.get("/api/v1/display/admin/exhibitions/$draft").status shouldBe 404
        displayDatabase
            .sql("SELECT COUNT(*) FROM exhibition_section_products WHERE product_id = 2")
            .query(Int::class.java)
            .single() shouldBe 0
    }

    @Test
    fun `목록은 id 내림차순 키셋으로 50개까지 낸다`() {
        val ids = (1..3).map { createDraft() }

        val first = adminApi.get("/api/v1/display/admin/exhibitions?size=2")
        val second = adminApi.get("/api/v1/display/admin/exhibitions?size=2&before=${first.map["nextBefore"]}")

        (first.map["items"] as List<*>).map { item -> (item as Map<*, *>)["exhibitionId"] } shouldBe
            listOf(ids[2].toInt(), ids[1].toInt())
        (second.map["items"] as List<*>).map { item -> (item as Map<*, *>)["exhibitionId"] } shouldBe
            listOf(ids[0].toInt())
        second.map["nextBefore"] shouldBe null
        adminApi.get("/api/v1/display/admin/exhibitions?size=51").status shouldBe 400
        adminApi.get("/api/v1/display/admin/exhibitions?size=0").status shouldBe 400
    }

    @Test
    fun `편집 경로는 토큰이 없으면 401이고 일반 사용자는 403이다`() {
        val calls = listOf(
            { api: Http -> api.get("/api/v1/display/admin/exhibitions") },
            { api: Http ->
                api.put("/api/v1/display/admin/exhibitions/1", mapOf("expectedVersion" to 1))
            },
            { api: Http ->
                api.post("/api/v1/display/admin/exhibitions/1/publish", mapOf("expectedVersion" to 1))
            },
            { api: Http -> api.post("/api/v1/display/admin/exhibitions/1/withdraw") },
            { api: Http ->
                api.delete("/api/v1/display/admin/exhibitions/1?expectedVersion=1")
            },
        )

        calls.forEach { call ->
            call(displayApi).status shouldBe 401
            call(displayApi.asUser(1)).status shouldBe 403
        }
    }
}
