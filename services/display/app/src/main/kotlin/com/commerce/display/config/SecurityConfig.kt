package com.commerce.display.config

import com.commerce.display.common.presentation.api.exception.ForbiddenAccessDeniedHandler
import com.commerce.display.common.presentation.api.exception.UnauthorizedEntryPoint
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

@Configuration
class SecurityConfig {
    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        unauthorizedEntryPoint: UnauthorizedEntryPoint,
        forbiddenAccessDeniedHandler: ForbiddenAccessDeniedHandler,
    ): SecurityFilterChain {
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
                authorize(HttpMethod.GET, "/api/v1/display/exhibitions/*", permitAll)
                authorize("/api/v1/display/admin/**", hasRole(ADMIN_ROLE))
                authorize(HttpMethod.GET, "/v3/api-docs", hasRole(ADMIN_ROLE))
                authorize("/actuator/health/**", permitAll)
                authorize("/error", permitAll)
                authorize(EndpointRequest.to("prometheus"), permitAll)
                authorize(anyRequest, denyAll)
            }
        }
        return http.build()
    }

    @Bean
    fun accessTokenClaimsValidator(): OAuth2TokenValidator<Jwt> {
        return AccessTokenClaimsValidator()
    }

    companion object {
        const val ADMIN_ROLE = "ADMIN"
    }
}
