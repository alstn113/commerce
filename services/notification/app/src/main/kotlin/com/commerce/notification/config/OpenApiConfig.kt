package com.commerce.notification.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {
    @Bean
    fun openApi(@Value("\${spring.application.name}") applicationName: String): OpenAPI {
        return OpenAPI()
            .info(Info().title(applicationName).version(API_VERSION))
            .components(
                Components()
                    .addSecuritySchemes(USER_JWT, userJwtScheme()),
            )
    }

    @Bean
    fun serversOmittingOpenApiCustomizer(): OpenApiCustomizer {
        return OpenApiCustomizer { openApi -> openApi.servers = null }
    }

    private fun userJwtScheme(): SecurityScheme {
        return SecurityScheme()
            .type(SecurityScheme.Type.HTTP)
            .scheme("bearer")
            .bearerFormat("JWT")
            .description(
                "user 서비스가 POST /api/v1/auth/tokens로 발급한 액세스 토큰(RS256)입니다. " +
                    "관리자 경로는 roles에 ADMIN이 있어야 합니다.",
            )
    }

    companion object {
        const val API_VERSION = "1.0.0"
        const val USER_JWT = "userJwt"
    }
}
