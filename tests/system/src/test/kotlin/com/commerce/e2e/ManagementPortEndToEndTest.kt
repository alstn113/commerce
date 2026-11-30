package com.commerce.e2e

import com.commerce.e2e.steps.AccountSteps
import com.commerce.support.Http
import com.commerce.support.TextHttp
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class ManagementPortEndToEndTest {
    private val accountSteps = AccountSteps(Http { E2eEnv.gatewayUrl })

    @Test
    fun `user는 관리 포트에서 prometheus만 익명으로 열고 주 포트에는 actuator가 없다`() {
        assertOnlyPrometheusIsOpen(E2eEnv.user, accessToken = loginToken())
    }

    @Test
    fun `coupon은 관리 포트에서 prometheus만 익명으로 열고 주 포트에는 actuator가 없다`() {
        assertOnlyPrometheusIsOpen(E2eEnv.coupon, accessToken = loginToken())
    }

    @Test
    fun `notification은 관리 포트에서 prometheus만 익명으로 열고 주 포트에는 actuator가 없다`() {
        assertOnlyPrometheusIsOpen(E2eEnv.notification, accessToken = loginToken())
    }

    @Test
    fun `order는 관리 포트에서 prometheus만 익명으로 열고 주 포트에는 actuator가 없다`() {
        assertOnlyPrometheusIsOpen(E2eEnv.order, accessToken = loginToken())
    }

    @Test
    fun `catalog는 관리 포트에서 prometheus만 익명으로 열고 주 포트에서는 열리지 않는다`() {
        assertOnlyPrometheusIsOpen(E2eEnv.catalog, accessToken = null)
    }

    @Test
    fun `display는 관리 포트에서 prometheus만 익명으로 열고 주 포트에는 actuator가 없다`() {
        assertOnlyPrometheusIsOpen(E2eEnv.display, accessToken = null)
    }

    @Test
    fun `노출 목록을 와일드카드로 넓혀도 prometheus 밖 엔드포인트는 접근 권한이 없어 열리지 않는다`() {
        val wide = E2eEnv.service(
            "user",
            E2eEnv.freePort(),
            "--spring.datasource.url=${E2eEnv.url("user_db")}",
            "--management.endpoints.web.exposure.include=*",
            name = "user-wide-exposure",
        )
        try {
            wide.awaitStarted()
            val accessToken = AccountSteps(Http { wide.url }).register(admin = true).accessToken

            TextHttp.get("${wide.managementUrl}/actuator/prometheus").status shouldBe 200
            WIDE_EXPOSURE_PATHS.forEach { path ->
                TextHttp.get(wide.managementUrl + path, accessToken).status shouldBe 404
            }
        } finally {
            wide.stop()
        }
    }

    @Test
    fun `관리 주소를 루프백이 아닌 값으로 풀면 기동하지 못한다`() {
        val open = E2eEnv.service(
            "user",
            E2eEnv.freePort(),
            "--spring.datasource.url=${E2eEnv.url("user_db")}",
            "--management.server.address=0.0.0.0",
            name = "user-open-management",
        )

        open.exitedWithFailure() shouldBe true
        open.log() shouldContain "management.server.address는 루프백이어야 합니다: 0.0.0.0"
    }

    private fun loginToken(): String {
        return accountSteps.register().accessToken
    }

    private fun assertOnlyPrometheusIsOpen(service: ServiceProcess, accessToken: String?) {
        val scraped = TextHttp.get("${service.managementUrl}/actuator/prometheus")
        scraped.status shouldBe 200
        (scraped.body as String) shouldContain "jvm_memory_used_bytes"
        CLOSED_PATHS.forEach { path ->
            listOf(401, 403, 404) shouldContain TextHttp.get(service.managementUrl + path).status
        }

        MAIN_PORT_PATHS.forEach { path ->
            val response = TextHttp.get(service.url + path, accessToken)
            response.status shouldNotBe 200
            if (accessToken != null) {
                response.status shouldBe 404
            }
        }
    }

    companion object {
        private val CLOSED_PATHS = listOf(
            "/actuator",
            "/actuator/health",
            "/actuator/env",
            "/actuator/loggers",
            "/actuator/beans",
            "/api/v1/orders",
            "/api/v1/cart",
            "/api/v1/catalog/search",
        )
        private val WIDE_EXPOSURE_PATHS = listOf(
            "/actuator/health",
            "/actuator/env",
            "/actuator/loggers",
            "/actuator/beans",
            "/actuator/configprops",
            "/actuator/heapdump",
            "/actuator/threaddump",
            "/actuator/mappings",
        )
        private val MAIN_PORT_PATHS = listOf(
            "/actuator",
            "/actuator/prometheus",
            "/actuator/health",
            "/actuator/env",
            "/actuator/loggers",
        )
    }
}
