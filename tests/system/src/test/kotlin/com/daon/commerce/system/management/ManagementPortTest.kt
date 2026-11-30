package com.daon.commerce.system.management

import com.daon.commerce.catalog.CatalogApplication
import com.daon.commerce.coupon.CouponApplication
import com.daon.commerce.display.DisplayApplication
import com.daon.commerce.notification.NotificationApplication
import com.daon.commerce.order.OrderApplication
import com.daon.commerce.system.support.CatalogContainers
import com.daon.commerce.system.support.CatalogEnv
import com.daon.commerce.system.support.DisplayContainers
import com.daon.commerce.system.support.DisplayEnv
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.TestTokens
import com.daon.commerce.system.support.TextHttp
import com.daon.commerce.user.UserApplication
import com.daon.commerce.user.application.AccessTokenIssuer
import com.daon.commerce.user.domain.UserRole
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.BeanCreationException
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import java.net.ServerSocket
import java.time.Instant
import java.util.UUID

class ManagementPortTest {
    @Test
    fun `user는 관리 포트에서 prometheus만 익명으로 열고 주 포트에는 actuator가 없다`() {
        start(
            application = UserApplication::class.java,
            configName = "user",
            "--spring.datasource.url=${Env.url("user_db")}",
        ).use { context ->
            val accessToken = context
                .getBean(AccessTokenIssuer::class.java)
                .issue(
                    userId = 1,
                    role = UserRole.USER,
                    issuedAt = Instant.now(),
                ).accessToken
            assertOnlyPrometheusIsOpen(context, accessToken)
        }
    }

    @Test
    fun `coupon은 관리 포트에서 prometheus만 익명으로 열고 주 포트에는 actuator가 없다`() {
        start(
            application = CouponApplication::class.java,
            configName = "coupon",
            "--coupon.jobs-enabled=false",
            "--spring.datasource.url=${Env.url("coupon_db")}",
            "--spring.data.redis.host=${Env.redis.host}",
            "--spring.data.redis.port=${Env.redis.getMappedPort(REDIS_PORT)}",
        ).use { context -> assertOnlyPrometheusIsOpen(context, accessToken = TestTokens.issue(1)) }
    }

    @Test
    fun `notification은 관리 포트에서 prometheus만 익명으로 열고 주 포트에는 actuator가 없다`() {
        start(
            application = NotificationApplication::class.java,
            configName = "notification",
            "--notification.jobs-enabled=false",
            "--spring.datasource.url=${Env.url("notification_db")}",
        ).use { context -> assertOnlyPrometheusIsOpen(context, accessToken = TestTokens.issue(1)) }
    }

    @Test
    fun `order는 관리 포트에서 prometheus만 익명으로 열고 주 포트에는 actuator가 없다`() {
        start(
            application = OrderApplication::class.java,
            configName = "order",
            "--commerce.jobs-enabled=false",
            "--spring.datasource.url=${Env.url("order_db")}",
            "--commerce.coupon-base-url=${Env.couponUrl}",
        ).use { context -> assertOnlyPrometheusIsOpen(context, accessToken = TestTokens.issue(1)) }
    }

    @Test
    fun `catalog는 관리 포트에서 prometheus만 익명으로 열고 주 포트에서는 열리지 않는다`() {
        start(
            application = CatalogApplication::class.java,
            configName = "catalog",
            "--commerce.jobs-enabled=false",
            "--catalog.opensearch.uri=http://localhost:1",
            "--catalog.indexing.auto-startup=false",
            "--catalog.indexing.bootstrap-reindex=false",
            "--catalog.ranking.consumer-group=catalog-ranking-management-${UUID.randomUUID()}",
            "--spring.data.redis.host=${CatalogEnv.rankingRedis.host}",
            "--spring.data.redis.port=${CatalogEnv.rankingRedis.getMappedPort(CatalogContainers.RANKING_REDIS_PORT)}",
        ).use { context -> assertOnlyPrometheusIsOpen(context, accessToken = null) }
    }

    @Test
    fun `display는 관리 포트에서 prometheus만 익명으로 열고 주 포트에는 actuator가 없다`() {
        start(
            application = DisplayApplication::class.java,
            configName = "display",
            "--spring.datasource.url=${Env.url("display_db")}",
            "--spring.data.redis.host=${DisplayEnv.redis.host}",
            "--spring.data.redis.port=${DisplayEnv.redis.getMappedPort(DisplayContainers.DISPLAY_REDIS_PORT)}",
        ).use { context -> assertOnlyPrometheusIsOpen(context, accessToken = null) }
    }

    @Test
    fun `노출 목록을 와일드카드로 넓혀도 prometheus 밖 엔드포인트는 접근 권한이 없어 열리지 않는다`() {
        start(
            application = UserApplication::class.java,
            configName = "user",
            "--management.endpoints.web.exposure.include=*",
            "--spring.datasource.url=${Env.url("user_db")}",
        ).use { context ->
            val accessToken = context
                .getBean(AccessTokenIssuer::class.java)
                .issue(
                    userId = 1,
                    role = UserRole.ADMIN,
                    issuedAt = Instant.now(),
                ).accessToken
            val management = "http://127.0.0.1:${context.environment.getRequiredProperty("management.server.port")}"

            TextHttp.get("$management/actuator/prometheus").status shouldBe 200
            WIDE_EXPOSURE_PATHS.forEach { path ->
                TextHttp.get(management + path, accessToken).status shouldBe 404
            }
        }
    }

    @Test
    fun `관리 주소를 루프백이 아닌 값으로 풀면 기동하지 못한다`() {
        val failure = shouldThrow<BeanCreationException> {
            start(
                application = UserApplication::class.java,
                configName = "user",
                "--management.server.address=0.0.0.0",
                "--spring.datasource.url=${Env.url("user_db")}",
            )
        }

        failure.stackTraceToString() shouldContain "management.server.address는 루프백이어야 합니다: 0.0.0.0"
    }

    private fun start(
        application: Class<*>,
        configName: String,
        vararg arguments: String,
    ): ServletWebServerApplicationContext {
        return SpringApplicationBuilder(application)
            .properties("spring.config.name=$configName")
            .profiles(Env.TEST_PROFILE)
            .run(
                "--server.port=0",
                "--management.server.port=${freePort()}",
                "--spring.kafka.bootstrap-servers=${Env.kafka.bootstrapServers}",
                "--spring.kafka.listener.auto-startup=false",
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=${Env.jwkSetUri}",
                *arguments,
            ) as ServletWebServerApplicationContext
    }

    private fun assertOnlyPrometheusIsOpen(context: ServletWebServerApplicationContext, accessToken: String?) {
        val management = "http://127.0.0.1:${context.environment.getRequiredProperty("management.server.port")}"
        val scraped = TextHttp.get("$management/actuator/prometheus")
        scraped.status shouldBe 200
        (scraped.body as String) shouldContain "jvm_memory_used_bytes"
        CLOSED_PATHS.forEach { path -> listOf(401, 403, 404) shouldContain TextHttp.get(management + path).status }

        val main = "http://127.0.0.1:${context.webServer!!.port}"
        MAIN_PORT_PATHS.forEach { path ->
            val response = TextHttp.get(main + path, accessToken)
            response.status shouldNotBe 200
            if (accessToken != null) {
                response.status shouldBe 404
            }
        }
    }

    private fun freePort(): Int {
        return ServerSocket(0).use { socket -> socket.localPort }
    }

    companion object {
        private const val REDIS_PORT = 6379
        private val CLOSED_PATHS = listOf(
            "/actuator",
            "/actuator/health",
            "/actuator/env",
            "/actuator/loggers",
            "/actuator/beans",
            "/orders",
            "/cart",
            "/catalog/search",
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
