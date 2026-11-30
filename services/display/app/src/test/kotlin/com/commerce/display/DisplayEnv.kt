package com.commerce.display

import com.commerce.support.Containers
import com.commerce.support.Images
import com.commerce.support.InternalService
import com.commerce.support.JwksStub
import com.commerce.support.TestClock
import com.commerce.support.valkeyCli
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.support.GenericApplicationContext
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.containers.GenericContainer
import java.time.Clock
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

object DisplayEnv {
    private val SECOND_SERVER_OFFSET: Duration = Duration.ofSeconds(1)
    private const val DISPLAY_REDIS_MAX_MEMORY = "64mb"

    val orderStub = OrderDisplayStub()

    // 왜: 운영 Redis처럼 메모리 상한과 LRU 제거를 걸어 전시 전용으로 둠(쿠폰용 Containers.valkey와 따로)
    val redis: GenericContainer<*> by lazy {
        GenericContainer(Images.valkey)
            .withExposedPorts(Containers.VALKEY_PORT)
            .withCommand(
                "valkey-server",
                "--maxmemory",
                DISPLAY_REDIS_MAX_MEMORY,
                "--maxmemory-policy",
                "allkeys-lru",
            ).also { container -> container.start() }
    }

    val databaseUrl: String
        get() {
            return Containers.mysql.jdbcUrl
        }

    val database: JdbcClient by lazy {
        JdbcClient.create(
            DriverManagerDataSource(databaseUrl, Containers.mysql.username, Containers.mysql.password),
        )
    }

    val startedApps = CopyOnWriteArrayList<ServletWebServerApplicationContext>()

    val app: ServletWebServerApplicationContext by lazy { startApp(TestClock) }

    val secondApp: ServletWebServerApplicationContext by lazy { startApp(OffsetClock(TestClock, SECOND_SERVER_OFFSET)) }

    val url: String by lazy { urlOf(app) }

    val secondUrl: String by lazy { urlOf(secondApp) }

    fun urlOf(context: ServletWebServerApplicationContext): String {
        return "http://localhost:${context.webServer!!.port}"
    }

    fun flushRedis() {
        redis.valkeyCli("FLUSHALL")
    }

    fun stopApp(context: ServletWebServerApplicationContext) {
        startedApps.remove(context)
        context.close()
    }

    fun startApp(
        clock: Clock,
        datasourceUrl: String = databaseUrl,
        vararg extraArguments: String,
    ): ServletWebServerApplicationContext {
        val context = SpringApplicationBuilder(DisplayApplication::class.java)
            .properties("spring.config.name=display")
            .profiles("test")
            .initializers(
                ApplicationContextInitializer<GenericApplicationContext> { applicationContext ->
                    applicationContext.beanFactory.registerSingleton("clock", clock)
                    applicationContext.beanFactory.registerSingleton("monotonicClock", TestMonotonicClock)
                },
            ).run(
                "--server.port=0",
                "--spring.datasource.url=$datasourceUrl",
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=${JwksStub.jwkSetUri}",
                "--commerce.internal-service-token=${InternalService.TOKEN}",
                "--display.order.base-url=${orderStub.url}",
                "--spring.data.redis.host=${redis.host}",
                "--spring.data.redis.port=${redis.getMappedPort(Containers.VALKEY_PORT)}",
                *extraArguments,
            ) as ServletWebServerApplicationContext
        startedApps += context
        return context
    }
}
