package com.commerce.system.support

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import tools.jackson.databind.JsonNode
import tools.jackson.dataformat.yaml.YAMLMapper
import java.io.File

class ManagementConfigTest :
    DescribeSpec({
        val rootDirectory = generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
            .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val appModules = gradleModuleDirectories()
            .filter { module -> module.startsWith("services/") && module.endsWith("/boot") }
        val yamlMapper = YAMLMapper()

        fun management(module: String, fileName: String): JsonNode {
            return yamlMapper.readTree(File(rootDirectory, "$module/src/main/resources/$fileName"))["management"]
        }

        describe("서비스 관리 포트 설정") {
            it("서비스 7개의 실행 모듈(boot)을 모두 읽는다") {
                appModules.size shouldBe 7
            }

            appModules.forEach { module ->
                it("$module: 관리 포트는 닫혀 있고 접근 기본값 none에 prometheus만 노출한다") {
                    val base = management(module, "application.yml")

                    base["server"]["port"].asInt() shouldBe -1
                    base["endpoints"]["access"]["default"].asString() shouldBe "none"
                    base["endpoints"]["web"]["exposure"]["include"].asString() shouldBe "prometheus"
                }

                it("$module: local 프로필은 관리 주소를 127.0.0.1로 좁힌다") {
                    management(module, "application-local.yml")["server"]["address"].asString() shouldBe "127.0.0.1"
                }
            }
        }
    })
