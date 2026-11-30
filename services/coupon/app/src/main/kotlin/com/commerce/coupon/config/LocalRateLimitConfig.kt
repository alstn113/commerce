package com.commerce.coupon.config

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

@Configuration
class LocalRateLimitConfig(@Value("\${coupon.first-come.local-limit-per-second:2000}") perSecond: Int) :
    WebMvcConfigurer {
    private val limiter = FixedWindowLimiter(perSecond)

    override fun addInterceptors(registry: InterceptorRegistry) {
        registry
            .addInterceptor(
                object : HandlerInterceptor {
                    override fun preHandle(
                        request: HttpServletRequest,
                        response: HttpServletResponse,
                        handler: Any,
                    ): Boolean {
                        if (limiter.tryAcquire()) {
                            return true
                        }
                        response.status = HttpStatus.TOO_MANY_REQUESTS.value()
                        response.setHeader("Retry-After", "1")
                        response.contentType = MediaType.APPLICATION_JSON_VALUE
                        response.writer.write("""{"code":"TOO_MANY_REQUESTS"}""")
                        return false
                    }
                },
            ).addPathPatterns("/api/v1/coupon-templates/*/entries/**", "/api/v1/coupon-templates/*/queue/**")
    }
}
