package com.daon.commerce.e2e

import com.daon.commerce.system.support.TextHttp
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class GatewayManagementEndToEndTest {
    @Test
    fun `gateway는 관리 포트에서 prometheus만 익명으로 열고 입구 요청 지표를 낸다`() {
        TextHttp.get("${E2eEnv.managementGatewayUrl}/.well-known/jwks.json").status shouldBe 200
        val management = "http://127.0.0.1:${E2eEnv.managementPort}"

        val scraped = TextHttp.get("$management/actuator/prometheus")

        scraped.status shouldBe 200
        (scraped.body as String) shouldContain "spring_cloud_gateway_requests_seconds_count{"
        listOf(
            "/actuator",
            "/actuator/health",
            "/actuator/env",
            "/actuator/loggers",
            "/actuator/beans",
            "/orders",
            "/cart",
        ).forEach { path -> TextHttp.get(management + path).status shouldBe 404 }
    }

    @Test
    fun `gateway 앞문으로는 actuator가 열리지 않는다`() {
        listOf("/actuator", "/actuator/prometheus", "/actuator/health").forEach { path ->
            TextHttp.get(E2eEnv.managementGatewayUrl + path).status shouldBe 404
        }
    }
}
