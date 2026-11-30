package com.commerce.system.support

import org.testcontainers.containers.GenericContainer

// 왜: 명령이 없거나 접속에 실패하면 표준출력이 비는데 종료 코드를 안 보면 빈 결과를 성공으로 읽게 됨
fun GenericContainer<*>.valkeyCli(vararg arguments: String): String {
    val result = execInContainer("valkey-cli", *arguments)
    val detail = result.stderr.ifBlank { result.stdout }
    check(result.exitCode == 0) { "valkey-cli ${arguments.joinToString(" ")} 실패(종료 코드 ${result.exitCode}): $detail" }
    return result.stdout
}
