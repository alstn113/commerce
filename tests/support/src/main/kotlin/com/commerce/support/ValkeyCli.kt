package com.commerce.support

import org.testcontainers.containers.GenericContainer

// 왜: valkey-cli는 오류 응답(ERR·NOPERM)에도 종료 코드 0을 돌려줘서 -e로 실패를 종료 코드에 드러내고, 그 코드를 봄
fun GenericContainer<*>.valkeyCli(vararg arguments: String): String {
    val result = execInContainer("valkey-cli", "-e", *arguments)
    val detail = result.stderr.ifBlank { result.stdout }
    check(result.exitCode == 0) { "valkey-cli ${arguments.joinToString(" ")} 실패(종료 코드 ${result.exitCode}): $detail" }
    return result.stdout
}
