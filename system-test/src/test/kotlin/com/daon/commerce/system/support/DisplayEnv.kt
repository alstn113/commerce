package com.daon.commerce.system.support

import com.daon.commerce.display.DisplayApplication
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

    val orderStub = OrderDisplayStub()

    val redis: GenericContainer<*> by lazy {
        DisplayContainers.displayRedis().also { container -> container.start() }
    }

    val database: JdbcClient by lazy {
        JdbcClient.create(DriverManagerDataSource(Env.url("display_db"), "root", "root"))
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
        redis.execInContainer("redis-cli", "FLUSHALL")
    }

    fun stopApp(context: ServletWebServerApplicationContext) {
        startedApps.remove(context)
        context.close()
    }

    fun startApp(
        clock: Clock,
        datasourceUrl: String = Env.url("display_db"),
        vararg extraArguments: String,
    ): ServletWebServerApplicationContext {
        val context = SpringApplicationBuilder(DisplayApplication::class.java)
            .properties("spring.config.name=display")
            .profiles(Env.TEST_PROFILE)
            .initializers(
                ApplicationContextInitializer<GenericApplicationContext> { applicationContext ->
                    applicationContext.beanFactory.registerSingleton("clock", clock)
                    applicationContext.beanFactory.registerSingleton("monotonicClockPort", TestMonotonicClock)
                },
            ).run(
                "--server.port=0",
                "--spring.datasource.url=$datasourceUrl",
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=${Env.jwkSetUri}",
                "--commerce.internal-service-token=${Env.internalServiceToken}",
                "--display.order.base-url=${orderStub.url}",
                "--spring.data.redis.host=${redis.host}",
                "--spring.data.redis.port=${redis.getMappedPort(DisplayContainers.DISPLAY_REDIS_PORT)}",
                *extraArguments,
            ) as ServletWebServerApplicationContext
        startedApps += context
        return context
    }
}
