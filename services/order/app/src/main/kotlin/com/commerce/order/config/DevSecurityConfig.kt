package com.commerce.order.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.core.annotation.Order
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain

// 왜: 가짜 PG를 만지는 /dev는 local·test 프로필에서만 열어야 해서 운영 보안 설정과 따로 둠
@Configuration(proxyBeanMethods = false)
@Profile("local", "test")
class DevSecurityConfig {
    @Bean
    @Order(0)
    fun devSecurityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http {
            securityMatcher("/dev/**")
            csrf { disable() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            authorizeHttpRequests {
                authorize(anyRequest, permitAll)
            }
        }
        return http.build()
    }
}
