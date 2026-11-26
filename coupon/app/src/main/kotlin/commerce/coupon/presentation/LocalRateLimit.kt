package commerce.coupon.presentation

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import java.util.concurrent.atomic.AtomicLong

/**
 * 서버별 속도 제한(로드맵 3단계): 선착순 경로는 서버 한 대가 1초에 정해진 수만 받고 넘치면 429.
 * 대기열이 뒤를 지키고, 이것은 대기열·Redis 자체를 지킵니다(JD 618의 서버별 토큰 버킷과 같은 자리).
 * shortcut: 1초 고정 창이라 창 경계에 최대 2배가 몰릴 수 있음, 경계 몰림이 문제되면 토큰 버킷으로.
 */
class FixedWindowLimiter(private val perSecond: Int, private val now: () -> Long = System::currentTimeMillis) {
    private val window = AtomicLong(-1)
    private val used = AtomicLong()

    fun tryAcquire(): Boolean {
        val sec = now() / 1000
        val w = window.get()
        if (w != sec && window.compareAndSet(w, sec)) used.set(0)
        return used.incrementAndGet() <= perSecond
    }
}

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
