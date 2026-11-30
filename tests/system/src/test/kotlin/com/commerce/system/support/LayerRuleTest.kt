package com.commerce.system.support

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import java.io.File

class LayerRuleTest :
    DescribeSpec({
        val rootDirectory = generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
            .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val modules = gradleModuleDirectories().filter { module -> module.startsWith("services/") }
        val sources = modules.flatMap { module -> readLayerSources(rootDirectory, module) }

        describe("계층 배치") {
            it("Gradle에 등록된 모든 서비스의 core·infra·app 모듈과 각 계층의 소스를 읽는다") {
                val projectPaths = gradleServiceProjectPaths()
                val expectedServices = projectPaths.filter { path -> ':' !in path }.toSet()
                val expectedModules = expectedServices.flatMap { service ->
                    listOf("$service/core", "$service/infra", "$service/app")
                }.toSet()
                val gradleModules = (projectPaths - expectedServices).map { path -> path.replace(':', '/') }.toSet()
                gradleModules shouldBe expectedModules
                modules
                    .filter { module -> module.startsWith("services/") && module != "services/gateway/app" }
                    .map { module -> module.removePrefix("services/") }
                    .toSet() shouldBe expectedModules
                expectedServices.forEach { service ->
                    LAYERS.forEach { layer ->
                        check(sources.any { source -> serviceOf(source) == service && source.layer == layer }) {
                            "$service 의 $layer 소스를 하나도 못 읽음"
                        }
                    }
                }
            }

            it("계층이 정해진 모듈에 산다(core = domain·application, infra = infra, app = presentation·조립)") {
                sources
                    .filter { source -> !isInExpectedModule(source) }
                    .map { source -> "${source.module}/${source.relativePath} (${source.layer})" }
                    .shouldBeEmpty()
            }
        }

        describe("유스케이스") {
            it("Service·Handler가 Service를 주입받지 않는다(공유는 Handler로)") {
                sources
                    .filter { source -> source.layer == "application" }
                    .flatMap { source -> findInjectedServices(source) }
                    .shouldBeEmpty()
            }

            it("Service의 진입은 operator fun invoke 하나다") {
                sources
                    .filter { source -> source.layer == "application" }
                    .flatMap { source -> findServicesWithOtherEntries(source) }
                    .shouldBeEmpty()
            }
        }
    })

private val LAYERS = listOf("domain", "application", "presentation", "infra")

// 왜: 위반 목록의 경로를 com/commerce/<서비스> 아래부터 보이게 패키지 뿌리 세 단계를 떼어 냄
private const val PACKAGE_ROOT_DEPTH = 3

private val PACKAGE_PATTERN = Regex("^package ([\\w.]+)", RegexOption.MULTILINE)

private val SERVICE_PACKAGE_PATTERN = Regex("^package com\\.commerce\\.(\\w+)", RegexOption.MULTILINE)

private val COMPONENT_CONSTRUCTOR_PATTERN =
    Regex("@(?:Service|Component)\\s+class (\\w+)\\((.*?)\\)\\s*\\{", RegexOption.DOT_MATCHES_ALL)

private val SERVICE_PARAMETER_PATTERN = Regex(":\\s*(\\w+Service)\\b")

private val SERVICE_CLASS_PATTERN = Regex("@Service\\s+class (\\w+)\\(.*?\\n}\\n", RegexOption.DOT_MATCHES_ALL)

private val PUBLIC_FUNCTION_PATTERN = Regex("\\n    (?:operator )?fun (\\w+)")

private fun readLayerSources(rootDirectory: File, module: String): List<LayerSource> {
    val baseDirectory = File(rootDirectory, "$module/src/main/kotlin")
    return baseDirectory
        .walkTopDown()
        .filter { file -> file.extension == "kt" }
        .map { file ->
            val text = file.readText()
            val packageName = PACKAGE_PATTERN.find(text)!!.groupValues[1]
            val layer = LAYERS.firstOrNull { candidate -> packageName.split('.').contains(candidate) } ?: "config"
            val relativePath = file
                .relativeTo(baseDirectory)
                .path
                .split('/')
                .drop(PACKAGE_ROOT_DEPTH)
                .joinToString("/")
            LayerSource(
                module = module,
                relativePath = relativePath,
                layer = layer,
                text = text,
            )
        }.toList()
}

private fun serviceOf(source: LayerSource): String {
    return SERVICE_PACKAGE_PATTERN.find(source.text)!!.groupValues[1]
}

private fun isInExpectedModule(source: LayerSource): Boolean {
    val moduleKind = source.module.substringAfterLast('/')
    return when (source.layer) {
        "domain", "application" -> moduleKind == "core"
        "infra" -> moduleKind == "infra"
        else -> moduleKind == "app"
    }
}

private fun findInjectedServices(source: LayerSource): List<String> {
    return COMPONENT_CONSTRUCTOR_PATTERN
        .findAll(source.text)
        .flatMap { classMatch ->
            val className = classMatch.groupValues[1]
            SERVICE_PARAMETER_PATTERN.findAll(classMatch.groupValues[2]).map { parameterMatch ->
                "${source.module}/${source.relativePath}: $className -> ${parameterMatch.groupValues[1]}"
            }
        }.toList()
}

private fun findServicesWithOtherEntries(source: LayerSource): List<String> {
    return SERVICE_CLASS_PATTERN
        .findAll(source.text)
        .mapNotNull { classMatch ->
            val publicFunctions = PUBLIC_FUNCTION_PATTERN
                .findAll(classMatch.value)
                .map { functionMatch -> functionMatch.groupValues[1] }
                .toList()
            if (publicFunctions == listOf("invoke")) {
                return@mapNotNull null
            }
            "${source.module}/${source.relativePath}: ${classMatch.groupValues[1]} $publicFunctions"
        }.toList()
}
