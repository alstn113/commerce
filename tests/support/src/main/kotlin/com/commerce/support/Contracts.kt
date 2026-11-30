package com.commerce.support

import java.io.File

object Contracts {
    // 왜: fixture를 tests/support 자원으로 옮기기 전까지(다른 서비스 시험이 경로로 읽음) 이 한 곳에서만 위치를 안다
    private val directory: File = generateSequence(File("").absoluteFile) { current -> current.parentFile }
        .first { current -> File(current, "settings.gradle.kts").exists() }
        .resolve("tests/system/src/test/resources/contracts")

    fun fixture(path: String): String {
        return File(directory, path).readText()
    }
}
