package com.commerce.catalog.common.presentation

import com.commerce.catalog.CatalogIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ErrorResponseApiTest : CatalogIntegrationTest() {
    @Test
    fun `없는 경로는 서비스 오류 계약의 본문을 준다`() {
        val notFound = catalogInternalApi.get("/internal/v1/none")
        notFound.status shouldBe 404
        notFound.body shouldBe mapOf("code" to "NOT_FOUND")
    }

    @Test
    fun `검색 조건이 틀리면 400과 틀린 필드 이름만 준다`() {
        val response = catalogApi.get("/api/v1/catalog/search?size=0")
        response.status shouldBe 400
        response.body shouldBe mapOf("code" to "BAD_REQUEST", "field" to "size")
    }
}
