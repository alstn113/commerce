package com.commerce.catalog.config

import com.commerce.catalog.common.presentation.api.exception.UnauthorizedEntryPoint
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain

@Configuration
class SecurityConfig {
    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        unauthorizedEntryPoint: UnauthorizedEntryPoint,
        internalServiceProperties: InternalServiceProperties,
    ): SecurityFilterChain {
        val internalServiceAuthorizationManager =
            InternalServiceAuthorizationManager(internalServiceProperties.internalServiceToken)
        http {
            csrf { disable() }
            httpBasic { disable() }
            formLogin { disable() }
            logout { disable() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            exceptionHandling { authenticationEntryPoint = unauthorizedEntryPoint }
            authorizeHttpRequests {
                authorize(HttpMethod.GET, "/api/v1/catalog/search", permitAll)
                authorize(HttpMethod.GET, "/api/v1/catalog/popular", permitAll)
                authorize("/internal/**", internalServiceAuthorizationManager)
                authorize(HttpMethod.GET, "/v3/api-docs", internalServiceAuthorizationManager)
                authorize("/actuator/health/**", permitAll)
                authorize("/error", permitAll)
                authorize(EndpointRequest.to("prometheus"), permitAll)
                authorize(anyRequest, denyAll)
            }
        }
        return http.build()
    }
}
