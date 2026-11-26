package commerce.coupon

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import java.time.Clock

@SpringBootApplication
class CouponApplication {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock = Clock.systemUTC()
}

fun main(args: Array<String>) {
    // 설정 파일은 coupon.yml: 주문 서비스 테스트가 두 앱을 한 클래스패스에 올려도 application.yml이 섞이지 않게.
    runApplication<CouponApplication>(*args) { setDefaultProperties(mapOf("spring.config.name" to "coupon")) }
}
