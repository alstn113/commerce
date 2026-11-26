package commerce.coupon.presentation

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/**
 * 서버별 속도 제한(로드맵 3단계): 선착순 경로는 서버 한 대가 1초에 정해진 수만 받고 넘치면 429.
 * 대기열이 뒤를 지키고, 이것은 대기열·Redis 자체를 지킵니다(Cloudflare Waiting Room이 입장 한도를 Worker별 몫으로 나눠 각자 판정하는 것과 같은 생각).
 * shortcut: 1초 고정 창이라 창 경계에 최대 2배가 몰릴 수 있음, 경계 몰림이 문제되면 토큰 버킷으로.
 */
class FixedWindowLimiter(private val perSecond: Int, private val nowNanos: () -> Long = System::nanoTime) {
    private var window = Long.MIN_VALUE
    private var used = 0

    // 창 바꾸기·초기화·증가를 한 잠금 안에서(나눠 두면 초기화가 새 창에 이미 센 요청을 지움). 서버당 초당 수천 번이라 잠금 비용은 작음
    @Synchronized
    fun tryAcquire(): Boolean {
        val w = Math.floorDiv(nowNanos(), 1_000_000_000L) // 단조 시계: 서버 시각을 되돌려도 창이 꼬이지 않음
        if (w != window) { window = w; used = 0 }
        if (used >= perSecond) return false // 거절은 세지 않음(한 창에 21억 번 넘게 와도 Int가 넘쳐 다시 열리지 않게)
        used++
        return true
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
