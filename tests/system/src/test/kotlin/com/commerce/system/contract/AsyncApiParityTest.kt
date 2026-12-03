package com.commerce.system.contract

import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import org.springframework.core.type.classreading.SimpleMetadataReaderFactory
import org.springframework.kafka.annotation.KafkaListener
import tools.jackson.databind.JsonNode
import tools.jackson.dataformat.yaml.YAMLMapper
import java.io.File

class AsyncApiParityTest {
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["order", "coupon", "catalog", "notification"])
    fun `서비스의 Kafka 소비자와 발행 토픽은 AsyncAPI 문서의 연산과 같다`(service: String) {
        val declared = declaredOperations(service)
        val implemented = implementedOperations(service)

        val differences =
            (implemented - declared).map { "코드에만 있음: $it" } + (declared - implemented).map { "문서에만 있음: $it" }
        withClue("docs/contracts/asyncapi/$service.yaml과 코드의 Kafka 연산이 다릅니다") {
            differences.sorted() shouldBe emptyList()
        }
    }

    @Test
    fun `Kafka를 쓰지 않는 서비스에는 AsyncAPI 문서가 없다`() {
        File(contractsDirectory(), "asyncapi").list().orEmpty().sorted() shouldBe
            listOf("catalog.yaml", "coupon.yaml", "notification.yaml", "order.yaml", "shared.yaml")
        listOf("user", "display", "gateway").forEach { service ->
            implementedOperations(service) shouldBe emptySet()
        }
    }

    private fun declaredOperations(service: String): Set<String> {
        val file = File(contractsDirectory(), "asyncapi/$service.yaml")
        val document = YAMLMapper().readTree(file)
        val operations = document["operations"]
        return operations
            .propertyNames()
            .map { name ->
                val operation = operations[name]
                val topic = resolve(operation["channel"], file)["address"].asString()
                if (operation["action"].asString() == "receive") {
                    val group = operation["bindings"]["kafka"]["groupId"]["enum"][0].asString()
                    "receive $topic group=$group"
                } else {
                    "send $topic"
                }
            }.toSet()
    }

    // 왜: 채널은 보내는 서비스의 문서에 있어서 받는 서비스는 다른 파일의 채널을 `$ref`로 가리킴
    private fun resolve(node: JsonNode, base: File): JsonNode {
        val reference = node["\$ref"]?.asString() ?: return node
        val file = reference
            .substringBefore(
                "#",
            ).let { path -> if (path.isEmpty()) base else File(base.parentFile, path) }
        val target = YAMLMapper().readTree(file).at(reference.substringAfter("#"))
        return resolve(target, file)
    }

    private fun implementedOperations(service: String): Set<String> {
        val listeners = listenersOf(service)
        val sources = sourcesOf(service)
        val constants = constantsOf(sources)
        val sends = mutableSetOf<String>()
        sources.filter { source -> source.contains("KafkaTemplate") }.forEach { source ->
            SEND_TOPIC.findAll(source).forEach { match -> sends += constants.resolve(match.groupValues[1]) }
            RECORD_TOPIC.findAll(source).forEach { match -> sends += constants.resolve(match.groupValues[1]) }
            DEAD_LETTER_CONSTANT.findAll(source).forEach { match -> sends += constants.resolve(match.groupValues[1]) }
            DEAD_LETTER_SUFFIX.findAll(source).forEach { match ->
                listeners.forEach { listener -> sends += listener.topic + constants.resolve(match.groupValues[1]) }
            }
        }
        return listeners.map { listener -> "receive ${listener.topic} group=${listener.group}" }.toSet() +
            sends.map { topic -> "send $topic" }
    }

    private fun listenersOf(service: String): List<Listener> {
        val readers = SimpleMetadataReaderFactory()
        return PathMatchingResourcePatternResolver()
            .getResources("classpath*:com/commerce/$service/**/*.class")
            .map { resource -> readers.getMetadataReader(resource).annotationMetadata }
            .filter { metadata -> metadata.hasAnnotatedMethods(KafkaListener::class.java.name) }
            .flatMap { metadata ->
                Class
                    .forName(metadata.className, false, javaClass.classLoader)
                    .declaredMethods
                    .mapNotNull { method ->
                        AnnotatedElementUtils.findMergedAnnotation(
                            method,
                            KafkaListener::class.java,
                        )
                    }.flatMap { listener ->
                        listener.topics.map { topic -> Listener(topic, groupOf(service, listener.groupId)) }
                    }
            }
    }

    // 왜: 그룹을 주석에 적지 않은 소비자는 서비스의 spring.kafka.consumer.group-id 설정을 씀
    private fun groupOf(service: String, groupId: String): String {
        val configured = groupId.ifBlank {
            val config = File(rootDirectory(), "services/$service/boot/src/main/resources/application.yml")
            YAMLMapper().readTree(config).at("/spring/kafka/consumer/group-id").asString()
        }
        return PLACEHOLDER_WITH_DEFAULT.replace(configured) { match -> match.groupValues[1] }
    }

    private fun sourcesOf(service: String): List<String> {
        return listOf("core", "infra", "api", "worker", "boot").flatMap { module ->
            File(rootDirectory(), "services/$service/$module/src/main/kotlin")
                .walkTopDown()
                .filter { file -> file.isFile && file.name.endsWith(".kt") }
                .map { file -> file.readText() }
                .toList()
        }
    }

    private fun constantsOf(sources: List<String>): Map<String, String> {
        return sources
            .flatMap { source ->
                CONSTANT
                    .findAll(source)
                    .map { match ->
                        match.groupValues[1] to
                            match.groupValues[2]
                    }.toList()
            }.toMap()
    }

    private fun Map<String, String>.resolve(token: String): String {
        val name = token.substringAfterLast('.')
        return checkNotNull(this[name]) { "토픽 상수를 소스에서 찾지 못했습니다: $token" }
    }

    private fun rootDirectory(): File {
        return generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
            .first { directory -> File(directory, "settings.gradle.kts").isFile }
    }

    private fun contractsDirectory(): File {
        return File(checkNotNull(System.getProperty("contracts.directory")))
    }

    private data class Listener(val topic: String, val group: String)

    companion object {
        private val PLACEHOLDER_WITH_DEFAULT = Regex("\\$\\{[^:}]+:([^}]*)}")
        private val CONSTANT = Regex("const val (\\w+)\\s*=\\s*\"([^\"]*)\"")
        private val SEND_TOPIC = Regex("\\.send\\(\\s*([\\w.]+)\\s*,")
        private val RECORD_TOPIC = Regex("ProducerRecord<[^>]*>\\(\\s*([\\w.]+)\\s*,")
        private val DEAD_LETTER_CONSTANT = Regex("TopicPartition\\(\\s*([A-Z_][\\w.]*)\\s*,")
        private val DEAD_LETTER_SUFFIX = Regex("TopicPartition\\(\\s*\"\\$\\{record\\.topic\\(\\)}\\$(\\w+)\"")
    }
}
