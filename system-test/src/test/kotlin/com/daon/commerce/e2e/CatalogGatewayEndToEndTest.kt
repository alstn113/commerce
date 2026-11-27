package com.daon.commerce.e2e

import com.daon.commerce.system.support.Http
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CatalogGatewayEndToEndTest {
    private val environment = E2eEnv

    @Test
    fun `gateway의 catalog 라우트는 catalog 서비스의 응답을 그대로 돌려준다`() {
        val direct = Http { environment.catalogUrl }.get("/catalog/other")
        val viaGateway = Http { environment.gatewayUrl }.get("/catalog/other")

        direct.status shouldBe 401
        direct.map["code"] shouldBe "UNAUTHORIZED"
        viaGateway shouldBe direct
    }

    @Test
    fun `catalog 라우트는 읽기가 아닌 메서드를 catalog로 보내지 않는다`() {
        Http { environment.gatewayUrl }.post("/catalog/search").status shouldBe 404
    }
}
