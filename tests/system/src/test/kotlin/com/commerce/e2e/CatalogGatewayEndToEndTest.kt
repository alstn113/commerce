package com.commerce.e2e

import com.commerce.system.support.Http
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CatalogGatewayEndToEndTest {
    private val environment = E2eEnv

    @Test
    fun `gateway의 catalog 라우트는 공개 검색과 인기 경로의 응답을 catalog 서비스 그대로 돌려준다`() {
        listOf("/api/v1/catalog/search?q=abc&size=0", "/api/v1/catalog/popular?limit=0").forEach { path ->
            val direct = Http { environment.catalogUrl }.get(path)
            val viaGateway = Http { environment.gatewayUrl }.get(path)

            direct.status shouldBe 400
            direct.map["code"] shouldBe "BAD_REQUEST"
            viaGateway shouldBe direct
        }
    }

    @Test
    fun `공개 검색과 인기 경로 밖의 catalog 경로는 catalog로 보내지 않고 gateway가 404로 답한다`() {
        val direct = Http { environment.catalogUrl }.get("/api/v1/catalog/other")
        val gateway = Http { environment.gatewayUrl }

        direct.status shouldBe 401
        listOf(
            "/api/v1/catalog/other",
            "/api/v1/catalog/search/extra",
            "/api/v1/catalog/popular/extra",
            "/api/v1/catalog",
        ).forEach { path ->
            gateway.get(path).status shouldBe 404
        }
    }

    @Test
    fun `catalog 라우트는 읽기가 아닌 메서드를 catalog로 보내지 않는다`() {
        Http { environment.gatewayUrl }.post("/api/v1/catalog/search").status shouldBe 404
    }
}
