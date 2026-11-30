package com.commerce.display

import com.commerce.display.viewing.infra.cache.LocalExhibitionSnapshotCache
import com.commerce.display.viewing.infra.head.LocalCachedExhibitionHeadAdapter
import com.commerce.support.Images
import com.commerce.support.TestClock
import com.github.dockerjava.api.DockerClient
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.GenericContainer
import org.testcontainers.mysql.MySQLContainer
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

object DisplayFaultEnv {
    const val HEAD_LEASE = "2s"
    private const val SOCKET_TIMEOUT_MILLIS = 2_000
    private val paused = ConcurrentHashMap.newKeySet<String>()

    val mysql: MySQLContainer by lazy {
        MySQLContainer(Images.mysql)
            .withDatabaseName("display_db")
            .withUsername("root")
            .withPassword("root")
            .also { container -> container.start() }
    }

    private val jdbcUrl: String
        get() {
            return mysql.jdbcUrl +
                "?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true" +
                "&connectTimeout=1000&socketTimeout=$SOCKET_TIMEOUT_MILLIS"
        }

    val database: JdbcClient by lazy {
        JdbcClient.create(DriverManagerDataSource(mysql.jdbcUrl, "root", "root"))
    }

    val app: ServletWebServerApplicationContext by lazy {
        DisplayEnv.startApp(TestClock, jdbcUrl, "--display.head.lease=$HEAD_LEASE")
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
