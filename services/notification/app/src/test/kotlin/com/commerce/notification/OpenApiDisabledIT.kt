package com.commerce.notification

import com.commerce.support.Containers
import com.commerce.support.Http
import com.commerce.support.JwksStub
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext

class OpenApiDisabledIT {
    @Test
    fun `운영 설정으로 문서를 끄면 인증해도 문서 경로가 없다`() {
        SpringApplicationBuilder(NotificationApplication::class.java)
            .properties("spring.config.name=notification")
            .profiles("test")
            .run(
                "--server.port=0",
                "--notification.jobs-enabled=false",
                "--springdoc.api-docs.enabled=false",
                "--spring.datasource.url=${Containers.mysql.jdbcUrl}",
                "--spring.datasource.username=${Containers.mysql.username}",
                "--spring.datasource.password=${Containers.mysql.password}",
                "--spring.kafka.bootstrap-servers=${Containers.kafka.bootstrapServers}",
                "--spring.kafka.listener.auto-startup=false",
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=${JwksStub.jwkSetUri}",
            ).use { context ->
                val port = (context as ServletWebServerApplicationContext).webServer!!.port

                Http { "http://localhost:$port" }.asAdmin().get("/v3/api-docs").status shouldBe 404
            }
    }
}
