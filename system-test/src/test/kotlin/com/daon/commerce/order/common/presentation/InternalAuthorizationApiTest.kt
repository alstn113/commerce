package com.daon.commerce.order.common.presentation

import com.daon.commerce.order.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.daon.commerce.system.support.AbstractApiTest
import com.daon.commerce.system.support.Env
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class InternalAuthorizationApiTest : AbstractApiTest() {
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
        val response = orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, Env.internalServiceToken).get(INTERNAL_PATH)

        response.status shouldBe 404
    }

    companion object {
        private const val INTERNAL_PATH = "/internal/not-existing"
    }
}
