package com.commerce.e2e

import com.commerce.support.Containers
import org.testcontainers.containers.GenericContainer
import java.util.concurrent.CompletableFuture

// 왜: E2eEnv 안의 람다는 E2eEnv 초기화가 끝나야 다른 스레드에서 돌 수 있어 교착하므로 컨테이너를 병렬로 띄우는 일은 밖에 둠
fun startE2eContainers(displayRedis: GenericContainer<*>, rankingRedis: GenericContainer<*>) {
    listOf<() -> Unit>(
        { Containers.mysql.jdbcUrl },
        { Containers.kafka.bootstrapServers },
        { Containers.valkey.host },
        { Containers.openSearchUrl },
        { displayRedis.start() },
        { rankingRedis.start() },
    ).map { start -> CompletableFuture.runAsync { start() } }.forEach { started -> started.join() }
}
