package com.commerce.support

import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.io.File

object Contracts {
    // 왜: fixture를 tests/support 자원으로 옮기기 전까지(다른 서비스 시험이 경로로 읽음) 이 한 곳에서만 위치를 안다
    private val directory: File = generateSequence(File("").absoluteFile) { current -> current.parentFile }
        .first { current -> File(current, "settings.gradle.kts").exists() }
        .resolve("tests/system/src/test/resources/contracts")

    fun fixture(path: String): String {
        return File(directory, path).readText()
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
