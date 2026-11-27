package commerce.coupon.config

import commerce.coupon.common.presentation.api.exception.UnauthorizedEntryPoint
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain

@Configuration
@EnableConfigurationProperties(InternalServiceProperties::class)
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
            oauth2ResourceServer {
                authenticationEntryPoint = unauthorizedEntryPoint
                jwt { }
            }
            authorizeHttpRequests {
                authorize("/internal/**", internalServiceAuthorizationManager)
                authorize("/actuator/health/**", permitAll)
                authorize("/error", permitAll)
                authorize(anyRequest, authenticated)
            }
        }
        return http.build()
    }
}
