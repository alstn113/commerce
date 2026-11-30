package com.commerce.e2e

import com.commerce.system.support.TextHttp
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.TimeUnit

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
            "/api/v1/orders",
            "/api/v1/cart",
        ).forEach { path -> TextHttp.get(management + path).status shouldBe 404 }
    }

    @Test
    fun `gateway는 관리 주소를 루프백이 아닌 값으로 풀면 기동하지 못한다`() {
        val logFile = File("build/e2e-wildcard-management-gateway.log")
        val process = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path,
            "-jar",
            System.getProperty("gateway.jar"),
            "--server.port=${freePort()}",
            "--management.server.port=${freePort()}",
            "--management.server.address=0.0.0.0",
        ).redirectErrorStream(true)
            .redirectOutput(logFile)
            .also { processBuilder -> processBuilder.environment().remove("MANAGEMENT_SERVER_PORT") }
            .start()

        try {
            process.waitFor(STARTUP_FAILURE_TIMEOUT_SECONDS, TimeUnit.SECONDS) shouldBe true
            process.exitValue() shouldNotBe 0
            logFile.readText() shouldContain "management.server.address는 루프백이어야 합니다: 0.0.0.0"
        } finally {
            process.destroyForcibly()
        }
    }

    @Test
    fun `gateway 앞문으로는 actuator가 열리지 않는다`() {
        listOf("/actuator", "/actuator/prometheus", "/actuator/health").forEach { path ->
            TextHttp.get(E2eEnv.managementGatewayUrl + path).status shouldBe 404
        }
    }

    private fun freePort(): Int {
        return ServerSocket(0).use { socket -> socket.localPort }
    }

    companion object {
        private const val STARTUP_FAILURE_TIMEOUT_SECONDS = 90L
    }
}
