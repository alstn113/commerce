package com.commerce.gateway

import com.commerce.support.Http
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class CatalogGatewayApiTest {
    private val gateway = Http { GatewayEnv.gatewayUrl }
    private val upstream = Http { GatewayEnv.upstream.url }

    @BeforeEach
    fun clean() {
        GatewayEnv.upstream.reset()
    }

    @Test
    fun `gateway의 catalog 라우트는 공개 검색과 인기 경로의 응답을 catalog 서비스 그대로 돌려준다`() {
        listOf("/api/v1/catalog/search?q=abc&size=0", "/api/v1/catalog/popular?limit=0").forEach { path ->
            val direct = upstream.get(path)
            val viaGateway = gateway.get(path)

            direct.status shouldBe 400
            direct.map["code"] shouldBe "BAD_REQUEST"
            viaGateway shouldBe direct
        }
    }

    @Test
    fun `공개 검색과 인기 경로 밖의 catalog 경로는 catalog로 보내지 않고 gateway가 404로 답한다`() {
        upstream.get("/api/v1/catalog/other").status shouldBe 401
        GatewayEnv.upstream.reset()

        listOf(
            "/api/v1/catalog/other",
            "/api/v1/catalog/search/extra",
            "/api/v1/catalog/popular/extra",
            "/api/v1/catalog",
        ).forEach { path ->
            gateway.get(path).status shouldBe 404
        }

        GatewayEnv.upstream.requests.shouldBeEmpty()
    }

    @Test
    fun `catalog 라우트는 읽기가 아닌 메서드를 catalog로 보내지 않는다`() {
        gateway.post("/api/v1/catalog/search").status shouldBe 404

        GatewayEnv.upstream.requests.shouldBeEmpty()
    }
}
