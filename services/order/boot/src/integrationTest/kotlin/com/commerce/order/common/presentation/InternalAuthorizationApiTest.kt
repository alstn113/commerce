package com.commerce.order.common.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.support.InternalService
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class InternalAuthorizationApiTest : OrderIntegrationTest() {
    @Test
    fun `서비스 토큰이 없는 내부 호출은 401이다`() {
        val response = orderApi.get(INTERNAL_PATH)

        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    @Test
    fun `서비스 토큰이 틀린 내부 호출은 401이다`() {
        val response = orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, "wrong-token").get(INTERNAL_PATH)

        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    @Test
    fun `일반 사용자와 관리자 JWT는 서비스 토큰이 없으면 내부 호출을 거절당한다`() {
        val byUser = orderApi.asUser(1).get(INTERNAL_PATH)
        val byAdmin = orderApi.asAdmin().get(INTERNAL_PATH)

        byUser.status shouldBe 403
        byUser.map["code"] shouldBe "FORBIDDEN"
        byAdmin.status shouldBe 403
        byAdmin.map["code"] shouldBe "FORBIDDEN"
    }

    @Test
    fun `맞는 서비스 토큰은 보안을 통과해 경로 처리까지 간다`() {
        val response = orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, InternalService.TOKEN).get(INTERNAL_PATH)

        response.status shouldBe 404
    }

    @Test
    fun `실제 내부 경로는 모두 서비스 토큰 보안 아래에 있어 토큰이 있어야만 읽는다`() {
        val internalApi = orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, InternalService.TOKEN)

        INTERNAL_ROUTES.forEach { path ->
            orderApi.get(path).status shouldBe 401
            orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, "wrong").get(path).status shouldBe 401
            orderApi.asUser(1).get(path).status shouldBe 403
            orderApi.asAdmin().get(path).status shouldBe 403
            internalApi.get(path).status shouldBe 200
        }
    }

    companion object {
        private const val INTERNAL_PATH = "/internal/not-existing"
        private const val WINDOW = "from=2026-11-26T03:00:00Z&to=2026-11-26T03:00:01Z"
        private val INTERNAL_ROUTES = listOf(
            "/internal/v1/products?ids=1",
            "/internal/v1/products/scan",
            "/internal/v1/products/search?q=상품",
            "/internal/v1/display/products?ids=1",
            "/internal/v1/product-sales?$WINDOW",
            "/internal/v1/product-sales/top?$WINDOW&limit=10",
        )
    }
}
