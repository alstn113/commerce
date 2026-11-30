package com.commerce.system.contract

import com.commerce.catalog.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.notification.NotificationApplication
import com.commerce.system.support.AbstractApiTest
import com.commerce.system.support.CatalogApiEnv
import com.commerce.system.support.DisplayEnv
import com.commerce.system.support.Env
import com.commerce.system.support.Http
import com.commerce.system.support.HttpResult
import com.commerce.system.support.TextHttp
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import tools.jackson.core.util.DefaultPrettyPrinter
import tools.jackson.core.util.Separators
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.json.JsonMapper
import java.io.File

class OpenApiSnapshotIT : AbstractApiTest() {
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["order", "coupon", "notification", "user", "catalog", "display"])
    fun `서비스의 OpenAPI 문서는 커밋한 스냅샷과 같다`(service: String) {
        val response = apiDocsOf(service)
        response.status shouldBe 200
        val document = response.map
        (document["openapi"] as String).startsWith("3.1") shouldBe true
        document.containsKey("servers") shouldBe false
        val info = document["info"] as Map<*, *>
        info["title"] shouldBe "$service-service"
        info["version"] shouldBe "1.0.0"
        val actual = canonicalJson(document)
        val snapshot = File(snapshotDirectory(), "$service.json")
        if (System.getProperty(UPDATE_PROPERTY) == "true") {
            snapshot.parentFile.mkdirs()
            snapshot.writeText(actual)
            return
        }
        withClue("$service 스냅샷이 없거나 다릅니다. API를 바꿨다면 $UPDATE_GUIDE") {
            snapshot.isFile shouldBe true
            actual shouldBe canonicalJson(jsonMapper.readValue(snapshot.readText(), Any::class.java))
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["order", "coupon", "notification", "user", "catalog", "display"])
    fun `인증 없이는 OpenAPI 문서를 받을 수 없다`(service: String) {
        TextHttp.get(baseUrlOf(service) + API_DOCS_PATH).status shouldBe 401
    }

    @Test
    fun `운영 설정으로 문서를 끄면 인증해도 문서 경로가 없다`() {
        SpringApplicationBuilder(NotificationApplication::class.java)
            .properties("spring.config.name=notification")
            .profiles(Env.TEST_PROFILE)
            .run(
                "--server.port=0",
                "--notification.jobs-enabled=false",
                "--springdoc.api-docs.enabled=false",
                "--spring.datasource.url=${Env.url("notification_db")}",
                "--spring.kafka.bootstrap-servers=${Env.kafka.bootstrapServers}",
                "--spring.kafka.listener.auto-startup=false",
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=${Env.jwkSetUri}",
            ).use { context ->
                val port = (context as ServletWebServerApplicationContext).webServer!!.port

                Http { "http://localhost:$port" }.asAdmin().get(API_DOCS_PATH).status shouldBe 404
            }
    }

    private fun apiDocsOf(service: String): HttpResult {
        if (service == "catalog") {
            val serviceToken = mapOf(INTERNAL_SERVICE_TOKEN_HEADER to Env.internalServiceToken)
            return Http(headers = serviceToken) { baseUrlOf(service) }.get(API_DOCS_PATH)
        }
        return Http { baseUrlOf(service) }.asAdmin().get(API_DOCS_PATH)
    }

    private fun baseUrlOf(service: String): String {
        return when (service) {
            "order" -> "http://localhost:${environment.getProperty("local.server.port")}"
            "coupon" -> Env.couponUrl
            "notification" -> "http://localhost:${Env.notificationApp.webServer!!.port}"
            "user" -> Env.userUrl
            "display" -> DisplayEnv.url
            "catalog" -> CatalogApiEnv.url
            else -> error("알 수 없는 서비스: $service")
        }
    }

    companion object {
        private const val API_DOCS_PATH = "/v3/api-docs"
        private const val UPDATE_PROPERTY = "openapi.update"
        private const val UPDATE_GUIDE =
            "`./gradlew :tests:system:test --tests '*OpenApiSnapshotIT*' -Popenapi.update=true`로 스냅샷을 새로 쓰고 diff를 리뷰하세요"
        private val jsonMapper: JsonMapper = JsonMapper.builder()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .enable(SerializationFeature.INDENT_OUTPUT)
            .defaultPrettyPrinter(
                DefaultPrettyPrinter(
                    Separators.createDefaultInstance().withObjectNameValueSpacing(Separators.Spacing.AFTER),
                ),
            ).build()

        private fun snapshotDirectory(): File {
            return File(checkNotNull(System.getProperty("api.documentDirectory")), "openapi")
        }

        private fun canonicalJson(document: Any?): String {
            return jsonMapper.writeValueAsString(document) + "\n"
        }
    }
}
