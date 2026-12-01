package com.commerce.display

import com.commerce.display.viewing.infra.cache.LocalExhibitionSnapshotCache
import com.commerce.display.viewing.infra.head.LocalCachedExhibitionHeadAdapter
import com.commerce.support.Containers
import com.commerce.support.TestClock
import com.github.dockerjava.api.DockerClient
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.jdbc.core.simple.JdbcClient
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.GenericContainer
import org.testcontainers.mysql.MySQLContainer
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

object DisplayFaultEnv {
    val HEAD_LEASE: Duration = Duration.ofSeconds(2)
    private const val SOCKET_TIMEOUT_MILLIS = 1_000
    private val paused = ConcurrentHashMap.newKeySet<String>()

    // 왜: 일시 정지 시험은 순차로 돌아 같은 JVM의 일반 앱과 MySQL을 나눠 써도 겹치지 않아, 컨테이너를 하나 더 띄우지 않음
    private val mysql: MySQLContainer
        get() {
            return Containers.mysql
        }

    private val jdbcUrl: String
        get() {
            return "${DisplayEnv.databaseUrl}&connectTimeout=1000&socketTimeout=$SOCKET_TIMEOUT_MILLIS"
        }

    val database: JdbcClient
        get() {
            return DisplayEnv.database
        }

    val app: ServletWebServerApplicationContext by lazy {
        // 왜: 소켓 시간 제한이 짧아 마이그레이션이 끊기지 않도록 일반 앱이 먼저 스키마를 만든 뒤 띄움
        DisplayEnv.app
        DisplayEnv.startApp(TestClock, jdbcUrl, "--display.head.lease=${HEAD_LEASE.toMillis()}ms")
    }

    val url: String by lazy { DisplayEnv.urlOf(app) }

    fun resetCaches() {
        app.getBean(LocalExhibitionSnapshotCache::class.java).clear()
        app.getBean(LocalCachedExhibitionHeadAdapter::class.java).clear()
        TestMonotonicClock.skip(Duration.ofMinutes(1))
    }

    fun pauseDatabase() {
        pause(mysql)
    }

    fun resumeDatabase() {
        resume(mysql)
    }

    fun pauseRedis(redis: GenericContainer<*>) {
        pause(redis)
    }

    fun resumeRedis(redis: GenericContainer<*>) {
        resume(redis)
    }

    private fun pause(container: GenericContainer<*>) {
        if (paused.add(container.containerId)) {
            dockerClient().pauseContainerCmd(container.containerId).exec()
        }
    }

    private fun resume(container: GenericContainer<*>) {
        if (paused.remove(container.containerId)) {
            dockerClient().unpauseContainerCmd(container.containerId).exec()
        }
    }

    private fun dockerClient(): DockerClient {
        return DockerClientFactory.instance().client()
    }
}
