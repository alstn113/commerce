package com.commerce.gateway

import com.commerce.support.Http
import com.commerce.support.TextHttp
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder

class GatewayManagementTest {
    @Test
    fun `gateway는 관리 포트에서 prometheus만 익명으로 열고 입구 요청 지표를 낸다`() {
        Http { GatewayEnv.managementGatewayUrl }.get("/.well-known/jwks.json").status shouldBe 200
        val management = "http://127.0.0.1:${GatewayEnv.managementPort}"

        val scraped = TextHttp.get("$management/actuator/prometheus")

        scraped.status shouldBe 200
        (scraped.body as String) shouldContain "spring_cloud_gateway_requests_seconds_count{"
        listOf(
            "/actuator",
            "/actuator/health",
            "/actuator/env",
            "/actuator/loggers",
            "/actuator/beans",
            "/api/v1/orders",
            "/api/v1/cart",
        ).forEach { path -> TextHttp.get(management + path).status shouldBe 404 }
    }

    @Test
    fun `gateway는 관리 주소를 루프백이 아닌 값으로 풀면 기동하지 못한다`() {
        val failure = shouldThrow<Exception> {
            SpringApplicationBuilder(GatewayApplication::class.java)
                .properties("spring.config.name=gateway")
                .web(WebApplicationType.REACTIVE)
                .run(
                    "--server.port=${GatewayEnv.freePort()}",
                    "--management.server.port=${GatewayEnv.freePort()}",
                    "--management.server.address=0.0.0.0",
                    *GatewayEnv.gatewayArguments(),
                )
        }

        generateSequence<Throwable>(failure) { cause -> cause.cause }.any { cause ->
            cause.message?.contains("management.server.address는 루프백이어야 합니다: 0.0.0.0") == true
        } shouldBe true
    }

    @Test
    fun `gateway 앞문으로는 actuator가 열리지 않는다`() {
        listOf("/actuator", "/actuator/prometheus", "/actuator/health").forEach { path ->
            TextHttp.get(GatewayEnv.managementGatewayUrl + path).status shouldBe 404
        }
    }
}
