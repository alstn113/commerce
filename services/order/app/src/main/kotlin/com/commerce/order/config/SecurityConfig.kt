package com.commerce.order.config

import com.commerce.order.common.presentation.api.exception.ForbiddenAccessDeniedHandler
import com.commerce.order.common.presentation.api.exception.UnauthorizedEntryPoint
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.web.SecurityFilterChain

@Configuration(proxyBeanMethods = false)
class SecurityConfig {
    companion object {
        const val ADMIN_ROLE = "ADMIN"
    }

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        unauthorizedEntryPoint: UnauthorizedEntryPoint,
        forbiddenAccessDeniedHandler: ForbiddenAccessDeniedHandler,
        commerceProperties: CommerceProperties,
    ): SecurityFilterChain {
        val internalServiceAuthorizationManager =
            InternalServiceAuthorizationManager(commerceProperties.internalServiceToken)
        http {
            csrf { disable() }
            httpBasic { disable() }
            formLogin { disable() }
            logout { disable() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            exceptionHandling {
                authenticationEntryPoint = unauthorizedEntryPoint
                accessDeniedHandler = forbiddenAccessDeniedHandler
            }
            oauth2ResourceServer {
                authenticationEntryPoint = unauthorizedEntryPoint
                accessDeniedHandler = forbiddenAccessDeniedHandler
                jwt { }
            }
            authorizeHttpRequests {
                authorize("/internal/**", internalServiceAuthorizationManager)
                authorize(HttpMethod.POST, "/api/v1/webhooks/toss", permitAll)
                authorize(HttpMethod.GET, "/api/v1/admin/products", hasRole(ADMIN_ROLE))
                authorize(HttpMethod.GET, "/api/v1/products", permitAll)
                authorize(HttpMethod.GET, "/api/v1/products/*", permitAll)
                authorize(HttpMethod.POST, "/api/v1/products", hasRole(ADMIN_ROLE))
                authorize(HttpMethod.PATCH, "/api/v1/products/*", hasRole(ADMIN_ROLE))
                authorize(HttpMethod.DELETE, "/api/v1/products/*", hasRole(ADMIN_ROLE))
                authorize(HttpMethod.GET, "/api/v1/products/*/skus", hasRole(ADMIN_ROLE))
                authorize(HttpMethod.POST, "/api/v1/products/*/skus", hasRole(ADMIN_ROLE))
                authorize(HttpMethod.PATCH, "/api/v1/products/*/skus/*", hasRole(ADMIN_ROLE))
                authorize(HttpMethod.DELETE, "/api/v1/products/*/skus/*", hasRole(ADMIN_ROLE))
                authorize("/actuator/health/**", permitAll)
                authorize("/error", permitAll)
                authorize(EndpointRequest.to("prometheus"), permitAll)
                authorize(anyRequest, authenticated)
            }
        }
        return http.build()
    }

    @Bean
    fun accessTokenClaimsValidator(): OAuth2TokenValidator<Jwt> {
        return AccessTokenClaimsValidator()
    }
}
