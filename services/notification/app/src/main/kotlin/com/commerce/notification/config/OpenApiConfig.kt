package com.commerce.notification.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {
    @Bean
    fun openApi(@Value("\${spring.application.name}") applicationName: String): OpenAPI {
        return OpenAPI().info(Info().title(applicationName).version(API_VERSION))
    }

    @Bean
    fun serversOmittingOpenApiCustomizer(): OpenApiCustomizer {
        return OpenApiCustomizer { openApi -> openApi.servers = null }
    }

    companion object {
        const val API_VERSION = "1.0.0"
    }
}
