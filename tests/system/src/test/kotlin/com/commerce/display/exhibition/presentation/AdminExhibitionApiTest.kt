package com.commerce.display.exhibition.presentation

import com.commerce.system.support.AbstractDisplayTest
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AdminExhibitionApiTest : AbstractDisplayTest() {
    @Test
    fun `토큰이 없으면 401이다`() {
        displayApi.post("/api/v1/display/admin/exhibitions", newExhibition()).status shouldBe 401
        displayApi.get("/api/v1/display/admin/exhibitions/1").status shouldBe 401
    }

    @Test
    fun `일반 사용자는 403이다`() {
        val response = displayApi.asUser(USER_ID).post("/api/v1/display/admin/exhibitions", newExhibition())

        response.status shouldBe 403
        response.map["code"] shouldBe "FORBIDDEN"
    }

    @Test
    fun `관리자는 초안을 만들고 다시 읽는다`() {
        val created = displayApi.asAdmin().post("/api/v1/display/admin/exhibitions", newExhibition())
        created.status shouldBe 201
        val exhibitionId = (created.map["exhibitionId"] as Number).toLong()
        created.map["version"] shouldBe 1

        val read = displayApi.asAdmin().get("/api/v1/display/admin/exhibitions/$exhibitionId")

        read.status shouldBe 200
        read.map["status"] shouldBe "DRAFT"
        read.map["title"] shouldBe "겨울 맞이 기획전"
        read.map["version"] shouldBe 1
        read.map["minServeVersion"] shouldBe 1
        (read.map["sections"] as List<*>).shouldBeEmpty()
    }

    @Test
    fun `제목이 비었거나 시작이 종료보다 늦으면 400 INVALID_EXHIBITION이다`() {
        val blankTitle = displayApi.asAdmin().post("/api/v1/display/admin/exhibitions", newExhibition(title = " "))
        val reversed = displayApi.asAdmin().post(
            "/api/v1/display/admin/exhibitions",
            newExhibition(startAt = "2026-12-15T00:00:00Z", endAt = "2026-12-01T00:00:00Z"),
        )
        val missingWindow = displayApi.asAdmin().post("/api/v1/display/admin/exhibitions", mapOf("title" to "제목"))

        listOf(blankTitle, reversed, missingWindow).forEach { response ->
            response.status shouldBe 400
            response.map["code"] shouldBe "INVALID_EXHIBITION"
        }
    }

    @Test
    fun `없는 지면은 404 EXHIBITION_NOT_FOUND이다`() {
        val response = displayApi.asAdmin().get("/api/v1/display/admin/exhibitions/999")

        response.status shouldBe 404
        response.map["code"] shouldBe "EXHIBITION_NOT_FOUND"
    }

    @Test
    fun `열어 둔 경로 밖은 거절하고 내부 경로는 열지 않는다`() {
        displayApi.get("/internal/anything").status shouldBe 401
        displayApi.asAdmin().get("/internal/anything").status shouldBe 403
        displayApi.get("/api/v1/display/other").status shouldBe 401
    }

    private fun newExhibition(
        title: String = "겨울 맞이 기획전",
        startAt: String = "2026-12-01T00:00:00Z",
        endAt: String = "2026-12-15T00:00:00Z",
    ): Map<String, Any> {
        return mapOf("title" to title, "startAt" to startAt, "endAt" to endAt)
    }

    companion object {
        private const val USER_ID = 7L
    }
}
