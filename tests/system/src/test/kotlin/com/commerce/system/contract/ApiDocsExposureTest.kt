package com.commerce.system.contract

import io.kotest.matchers.shouldBe
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.JsonNode
import tools.jackson.dataformat.yaml.YAMLMapper
import java.io.File

class ApiDocsExposureTest {
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["order", "coupon", "notification", "user", "catalog", "display"])
    fun `운영 기본 설정은 OpenAPI 문서를 끄고 local 프로필만 켠다`(service: String) {
        enabledOf(configOf(service, profile = null)) shouldBe false
        enabledOf(configOf(service, profile = "local")) shouldBe true
    }

    private fun configOf(service: String, profile: String?): File {
        val suffix = if (profile == null) "" else "-$profile"
        return File(resourceDirectory(service), "application$suffix.yml")
    }

    private fun resourceDirectory(service: String): File {
        val root = File(checkNotNull(System.getProperty("api.documentDirectory"))).parentFile.parentFile
        return File(root, "services/$service/app/src/main/resources")
    }

    private fun enabledOf(file: File): Boolean {
        val enabled: JsonNode = YAMLMapper().readTree(file)["springdoc"]["api-docs"]["enabled"]
        return enabled.asBoolean()
    }
}
