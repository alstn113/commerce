package com.commerce.catalog.common.presentation

import com.commerce.catalog.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.system.support.AbstractCatalogIntegrationTest
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class CatalogSecurityApiTest : AbstractCatalogIntegrationTest() {
    @Test
    fun `내부 경로는 토큰이 없으면 401이다`() {
        val response = catalogApi.get("/internal/anything")

        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    @Test
    fun `내부 경로는 토큰이 틀리면 401이다`() {
        val response = catalogApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, "wrong-token").get("/internal/anything")

        response.status shouldBe 401
    }

    @Test
    fun `내부 경로는 토큰이 맞으면 보안 검사를 통과한다`() {
        catalogInternalApi.get("/internal/anything").status shouldNotBe 401
    }

    @Test
    fun `검색과 인기 경로는 인증 없이 보안 검사를 통과한다`() {
        catalogApi.get("/api/v1/catalog/search").status shouldNotBe 401
        catalogApi.get("/api/v1/catalog/popular").status shouldNotBe 401
    }

    @Test
    fun `공개 경로라도 읽기가 아닌 메서드는 거절한다`() {
        catalogApi.post("/api/v1/catalog/search").status shouldBe 401
    }

    @Test
    fun `열어 둔 경로 밖은 인증이 없으면 401이다`() {
        catalogApi.get("/api/v1/products").status shouldBe 401
        catalogApi.get("/api/v1/catalog/other").status shouldBe 401
    }

    @Test
    fun `상태 확인 경로는 인증 없이 JSON으로 응답한다`() {
        val response = catalogApi.get("/actuator/health")

        response.status shouldNotBe 401
        response.body shouldNotBe null
    }
}
