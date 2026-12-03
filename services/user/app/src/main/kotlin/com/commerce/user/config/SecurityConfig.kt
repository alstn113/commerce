package com.commerce.user.config

import com.commerce.user.presentation.api.exception.ForbiddenAccessDeniedHandler
import com.commerce.user.presentation.api.exception.UnauthorizedEntryPoint
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.web.SecurityFilterChain

@Configuration(proxyBeanMethods = false)
class SecurityConfig {
    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        unauthorizedEntryPoint: UnauthorizedEntryPoint,
        forbiddenAccessDeniedHandler: ForbiddenAccessDeniedHandler,
        internalServiceProperties: InternalServiceProperties,
    ): SecurityFilterChain {
        val internalAuthorization = InternalServiceAuthorizationManager(internalServiceProperties.internalServiceToken)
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
                authorize("/internal/**", internalAuthorization)
                authorize(HttpMethod.POST, "/api/v1/users", permitAll)
                authorize(HttpMethod.POST, "/api/v1/auth/tokens", permitAll)
                authorize(HttpMethod.GET, "/.well-known/jwks.json", permitAll)
                authorize("/actuator/health/**", permitAll)
                authorize("/error", permitAll)
                authorize(EndpointRequest.to("prometheus"), permitAll)
                authorize(anyRequest, authenticated)
            }
        }
        return http.build()
    }

    @Bean
    fun jwtDecoder(jwkSet: JWKSet, userProperties: UserProperties): JwtDecoder {
        val signingKey = jwkSet.keys.single() as RSAKey
        val jwtDecoder = NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).build()
        jwtDecoder.setJwtValidator(
            DelegatingOAuth2TokenValidator(
                JwtValidators.createDefaultWithIssuer(userProperties.tokenIssuer),
                AccessTokenClaimsValidator(),
            ),
        )
        return jwtDecoder
    }
}
