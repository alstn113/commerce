package com.commerce.support

import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import tools.jackson.core.util.DefaultPrettyPrinter
import tools.jackson.core.util.Separators
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.json.JsonMapper
import tools.jackson.dataformat.yaml.YAMLMapper
import java.io.File

object OpenApiSnapshot {
    private const val UPDATE_PROPERTY = "openapi.update"
    private const val CONTRACTS_DIRECTORY_PROPERTY = "contracts.directory"

    private val jsonMapper: JsonMapper = JsonMapper
        .builder()
        .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
        .enable(SerializationFeature.INDENT_OUTPUT)
        .defaultPrettyPrinter(
            DefaultPrettyPrinter(
                Separators.createDefaultInstance().withObjectNameValueSpacing(Separators.Spacing.AFTER),
            ),
        ).build()

    private val yamlMapper: YAMLMapper = YAMLMapper()

    fun verify(service: String, response: HttpResult) {
        response.status shouldBe 200
        val document = response.map
        (document["openapi"] as String).startsWith("3.1") shouldBe true
        document.containsKey("servers") shouldBe false
        val info = document["info"] as Map<*, *>
        info["title"] shouldBe "$service-service"
        info["version"] shouldBe "1.0.0"
        val actual = canonicalJson(document)
        val snapshot = File(snapshotDirectory(), "$service.yaml")
        if (System.getProperty(UPDATE_PROPERTY) == "true") {
            snapshot.parentFile.mkdirs()
            snapshot.writeText(yamlMapper.writeValueAsString(document))
            return
        }
        withClue(
            "$service 스냅샷이 없거나 다릅니다. API를 바꿨다면 `./gradlew :services:$service:app:test --tests '*OpenApiSnapshotIT*' -P$UPDATE_PROPERTY=true`로 스냅샷을 새로 쓰고 diff를 리뷰하세요",
        ) {
            snapshot.isFile shouldBe true
            actual shouldBe canonicalJson(yamlMapper.readValue(snapshot.readText(), Any::class.java))
        }
    }

    private fun snapshotDirectory(): File {
        return File(checkNotNull(System.getProperty(CONTRACTS_DIRECTORY_PROPERTY)), "openapi")
    }

    private fun canonicalJson(document: Any?): String {
        return jsonMapper.writeValueAsString(document) + "\n"
    }
}
