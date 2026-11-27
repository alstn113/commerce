package commerce.coupon.config

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

@Configuration
class LocalRateLimit(@Value("\${coupon.first-come.local-limit-per-second:2000}") perSecond: Int) : WebMvcConfigurer {
    private val limiter = FixedWindowLimiter(perSecond)

    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(object : HandlerInterceptor {
            override fun preHandle(req: HttpServletRequest, res: HttpServletResponse, handler: Any): Boolean {
                if (limiter.tryAcquire()) return true
                res.status = 429
                res.setHeader("Retry-After", "1")
                res.contentType = "application/json"
                res.writer.write("""{"code":"TOO_MANY_REQUESTS"}""")
                return false
            }
        }).addPathPatterns("/coupon-templates/*/entries/**", "/coupon-templates/*/queue/**")
    }
}
