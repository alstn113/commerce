package com.commerce.support

import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper

object Contracts {
    fun fixture(path: String): String {
        val resource = checkNotNull(Contracts::class.java.getResource("/contracts/$path")) { "fixture가 없습니다: $path" }
        return resource.readText()
    }

    // 왜: 토픽 폴더 아래(legacy 포함)의 fixture를 jar 안에서도 찾아 `<토픽>/v1/…` 상대 경로로 돌려줌
    fun fixturePaths(topic: String): List<String> {
        return PathMatchingResourcePatternResolver()
            .getResources("classpath*:contracts/$topic/**/*.json")
            .map { resource -> resource.url.toString().substringAfter("/contracts/") }
    }

    // 왜: 생산자가 나중에 필드를 더해도 소비자가 읽어야 하므로 모든 객체에 모르는 필드를 얹어 소비자 모델이 열려 있는지 봄
    fun withUnknownFields(path: String): String {
        val json = jacksonObjectMapper().readTree(fixture(path))
        addUnknownFields(json)
        return json.toString()
    }

    private fun addUnknownFields(node: JsonNode) {
        if (node is ObjectNode) {
            val children = node.values().toList()
            node.put("addedLater", "x")
            children.forEach { child -> addUnknownFields(child) }
            return
        }
        node.values().toList().forEach { child -> addUnknownFields(child) }
    }
}
