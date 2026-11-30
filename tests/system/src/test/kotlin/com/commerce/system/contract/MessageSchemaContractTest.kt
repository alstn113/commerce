package com.commerce.system.contract

import com.commerce.catalog.config.RankingKafkaConfig
import com.commerce.catalog.indexing.domain.ProductEventTopics
import com.commerce.coupon.config.IssueRequestKafkaConfig
import com.commerce.coupon.firstcome.infra.kafka.ISSUE_REQUESTS_TOPIC
import com.commerce.coupon.usage.application.dto.PublishUsageResultCommand
import com.commerce.coupon.usage.application.dto.UsageCommandResult
import com.commerce.coupon.usage.application.dto.UsageOutcome
import com.commerce.coupon.usage.domain.UsageCommandType
import com.commerce.coupon.usage.infra.kafka.USAGE_RESULTS_TOPIC
import com.commerce.coupon.usage.infra.kafka.dto.UsageResultMessage
import com.commerce.notification.config.KafkaConsumerConfig
import com.commerce.order.config.UsageKafkaConfig
import com.commerce.order.outbox.application.MessageSigner
import com.commerce.order.outbox.infra.kafka.ORDER_EVENTS_TOPIC
import com.commerce.order.outbox.infra.kafka.USAGE_COMMANDS_TOPIC
import com.commerce.order.product.infra.kafka.PRODUCT_EVENTS_TOPIC
import com.networknt.schema.InputFormat
import com.networknt.schema.SchemaLocation
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SchemaRegistryConfig
import com.networknt.schema.SpecificationVersion
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import tools.jackson.dataformat.yaml.YAMLMapper
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.name

class MessageSchemaContractTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    fun `fixture는 해당 토픽의 JSON Schema를 통과한다`(fixture: String) {
        val topic = fixture.substringBefore("/")
        val json = fixtureJson(fixture)

        errorsOf(topic, schemaNameOf(topic, json), json).shouldBeEmpty()
    }

    @Test
    fun `모든 스키마를 fixture가 하나 이상 쓴다`() {
        val used = fixtureNames().map { fixture ->
            val topic = fixture.substringBefore("/")
            "$topic/v1/${schemaNameOf(topic, fixtureJson(fixture))}.schema.json"
        }.toSortedSet()

        used.toList() shouldBe schemaFiles().map { file -> file.relativeTo(schemaDirectory()).path }.sorted()
    }

    @Test
    fun `모르는 필드가 있어도 통과한다 - 소비자가 무시하는 열린 모델이다`() {
        val json = fixtureJson("order-events/v1/ORDER_PAID.json") as ObjectNode
        json.put("addedLater", "x")
        (json["data"] as ObjectNode).put("addedLater", 1)

        errorsOf("order-events", "ORDER_PAID", json).shouldBeEmpty()
    }

    @Test
    fun `필수 필드가 빠지거나 타입이 틀리면 거절한다`() {
        val missing = fixtureJson("order-events/v1/ORDER_PAID.json") as ObjectNode
        (missing["data"] as ObjectNode).remove("paidAmount")
        val wrongType = fixtureJson("order-events/v1/ORDER_PAID.json") as ObjectNode
        wrongType.put("orderId", "1")
        val unknownType = fixtureJson("coupon-usage-commands/v1/CONFIRM.json") as ObjectNode
        unknownType.put("type", "EXPIRE")
        val badTime = fixtureJson("order-events/v1/ORDER_PAID.json") as ObjectNode
        badTime.put("occurredAt", "어제")

        errorsOf("order-events", "ORDER_PAID", missing).shouldNotBeEmpty()
        errorsOf("order-events", "ORDER_PAID", wrongType).shouldNotBeEmpty()
        errorsOf("coupon-usage-commands", "CONFIRM", unknownType).shouldNotBeEmpty()
        errorsOf("order-events", "ORDER_PAID", badTime).shouldNotBeEmpty()
    }

    @Test
    fun `결과는 kind에 맞지 않는 outcome이나 보상 정보가 빠진 보상을 거절한다`() {
        val mismatched = fixtureJson("coupon-usage-results/v1/CONFIRM-CONFIRMED.json") as ObjectNode
        mismatched.put("kind", "RETRY")
        val noCoupon = fixtureJson("coupon-usage-results/v1/RESTORE-COMPENSATED.json") as ObjectNode
        noCoupon.remove("compensationCouponId")

        errorsOf("coupon-usage-results", "USAGE_RESULT", mismatched).shouldNotBeEmpty()
        errorsOf("coupon-usage-results", "USAGE_RESULT", noCoupon).shouldNotBeEmpty()
    }

    @Test
    fun `스키마 파일은 draft-07 메타 스키마를 통과한다`() {
        val metaSchema = registry.getSchema(SchemaLocation.of(SpecificationVersion.DRAFT_7.dialectId))

        schemaFiles().forEach { file ->
            metaSchema.validate(objectMapper.readTree(file.readText())).shouldBeEmpty()
        }
    }

    @Test
    fun `쿠폰이 보낼 수 있는 모든 결과는 스키마를 통과한다`() {
        UsageOutcome.entries.filter { outcome -> outcome != UsageOutcome.RESERVED }.forEach { outcome ->
            val compensated = outcome == UsageOutcome.COMPENSATED
            val command = PublishUsageResultCommand(
                commandId = 103,
                orderId = 55,
                usageId = "c4b1e1b0-7c53-4a3a-8d0e-0f6f4a5b2c11_9",
                type = UsageCommandType.RESTORE,
                result = UsageCommandResult(
                    outcome = outcome,
                    compensationCouponId = if (compensated) COMPENSATION_COUPON_ID else null,
                    expiresAt = if (compensated) Instant.parse("2026-12-03T03:00:00Z") else null,
                ),
            )
            val json = objectMapper.readTree(objectMapper.writeValueAsString(UsageResultMessage.from(command)))

            errorsOf("coupon-usage-results", "USAGE_RESULT", json).shouldBeEmpty()
        }
    }

    @Test
    fun `AsyncAPI 채널 주소와 서명 헤더는 코드의 상수와 같다`() {
        val asyncApi = asyncApi()
        val channels = asyncApi["channels"]
        val addresses = channels.propertyNames().map { name -> channels[name]["address"].asString() }

        addresses.sorted() shouldBe listOf(
            ORDER_EVENTS_TOPIC,
            "$ORDER_EVENTS_TOPIC${KafkaConsumerConfig.DEAD_LETTER_SUFFIX}",
            RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC,
            PRODUCT_EVENTS_TOPIC,
            ProductEventTopics.PRODUCT_EVENTS_DEAD_LETTER,
            USAGE_COMMANDS_TOPIC,
            "$USAGE_COMMANDS_TOPIC${IssueRequestKafkaConfig.DEAD_LETTER_SUFFIX}",
            USAGE_RESULTS_TOPIC,
            "$USAGE_RESULTS_TOPIC${UsageKafkaConfig.DEAD_LETTER_SUFFIX}",
            ISSUE_REQUESTS_TOPIC,
            "$ISSUE_REQUESTS_TOPIC${IssueRequestKafkaConfig.DEAD_LETTER_SUFFIX}",
        ).sorted()
        val signatureHeaders = asyncApi["components"]["messageTraits"]["SignedMessage"]["headers"]["properties"]
        signatureHeaders.propertyNames().toList() shouldBe listOf(MessageSigner.SIGNATURE_HEADER)
    }

    @Test
    fun `AsyncAPI가 가리키는 스키마 파일은 모두 있고 스키마 파일은 모두 AsyncAPI가 가리킨다`() {
        val references = asyncApi().findValues("\$ref")
            .map { reference -> reference.asString() }
            .filter { reference -> reference.startsWith("./schemas/") }
            .toSortedSet()

        references.forEach { reference -> File(apiDirectory(), reference.removePrefix("./")).isFile shouldBe true }
        val expected = schemaFiles().map { file -> "./schemas/${file.relativeTo(schemaDirectory()).path}" }
        references.toList() shouldBe expected.sorted()
    }

    companion object {
        private const val COMPENSATION_COUPON_ID = 42L
        private val TOPICS = listOf(
            "order-events",
            "product-events",
            "coupon-usage-commands",
            "coupon-usage-results",
            "coupon-issue-requests",
        )
        private val FIXED_SCHEMA_NAMES = mapOf(
            "product-events" to "PRODUCT_EVENT",
            "coupon-usage-results" to "USAGE_RESULT",
            "coupon-issue-requests" to "ISSUE_REQUEST",
        )
        private val objectMapper = jacksonObjectMapper()
        private val registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_7) { builder ->
            builder.schemaRegistryConfig(SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build())
        }

        @JvmStatic
        fun fixtures(): List<String> {
            return fixtureNames()
        }

        private fun fixtureNames(): List<String> {
            val root = Path.of(checkNotNull(MessageSchemaContractTest::class.java.getResource("/contracts")).toURI())
            return TOPICS.flatMap { topic ->
                Files.walk(root.resolve(topic)).use { paths ->
                    paths
                        .filter { path ->
                            Files.isRegularFile(path) && path.name.endsWith(".json") &&
                                !path.name.contains("vector")
                        }
                        .map { path -> root.relativize(path).toString() }
                        .toList()
                }
            }.sorted()
        }

        private fun fixtureJson(fixture: String): JsonNode {
            val resource = checkNotNull(MessageSchemaContractTest::class.java.getResource("/contracts/$fixture"))
            return objectMapper.readTree(resource.readText())
        }

        private fun schemaNameOf(topic: String, json: JsonNode): String {
            return FIXED_SCHEMA_NAMES[topic] ?: json["type"].asString()
        }

        private fun errorsOf(topic: String, schemaName: String, json: JsonNode): List<String> {
            val file = File(schemaDirectory(), "$topic/v1/$schemaName.schema.json")
            file.isFile shouldBe true
            val schema = registry.getSchema(
                SchemaLocation.of(file.toURI().toString()),
                file.readText(),
                InputFormat.JSON,
            )
            return schema.validate(json).map { error -> "${error.instanceLocation} ${error.message}" }
        }

        private fun apiDirectory(): File {
            return File(checkNotNull(System.getProperty("api.documentDirectory")))
        }

        private fun schemaDirectory(): File {
            return File(apiDirectory(), "schemas")
        }

        private fun schemaFiles(): List<File> {
            return schemaDirectory().walkTopDown().filter { file -> file.name.endsWith(".schema.json") }.toList()
        }

        private fun asyncApi(): JsonNode {
            return YAMLMapper().readTree(File(apiDirectory(), "asyncapi.yaml"))
        }
    }
}
