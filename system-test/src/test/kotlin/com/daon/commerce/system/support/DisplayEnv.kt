package com.daon.commerce.system.support

import com.daon.commerce.display.DisplayApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.support.GenericApplicationContext
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.containers.GenericContainer

object DisplayEnv {
    val orderStub = OrderDisplayStub()

    val redis: GenericContainer<*> by lazy {
        DisplayContainers.displayRedis().also { container -> container.start() }
    }

    val database: JdbcClient by lazy {
        JdbcClient.create(DriverManagerDataSource(Env.url("display_db"), "root", "root"))
    }

    val app: ServletWebServerApplicationContext by lazy { startApp() }

    val url: String by lazy { "http://localhost:${app.webServer!!.port}" }

    fun flushRedis() {
        redis.execInContainer("redis-cli", "FLUSHALL")
    }

    private fun startApp(): ServletWebServerApplicationContext {
        return SpringApplicationBuilder(DisplayApplication::class.java)
            .properties("spring.config.name=display")
            .profiles(Env.TEST_PROFILE)
            .initializers(
                ApplicationContextInitializer<GenericApplicationContext> { applicationContext ->
                    applicationContext.beanFactory.registerSingleton("clock", TestClock)
                },
            ).run(
                "--server.port=0",
                "--spring.datasource.url=${Env.url("display_db")}",
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=${Env.jwkSetUri}",
                "--commerce.internal-service-token=${Env.internalServiceToken}",
                "--display.order.base-url=${orderStub.url}",
                "--spring.data.redis.host=${redis.host}",
                "--spring.data.redis.port=${redis.getMappedPort(DisplayContainers.DISPLAY_REDIS_PORT)}",
            ) as ServletWebServerApplicationContext
    }
}
