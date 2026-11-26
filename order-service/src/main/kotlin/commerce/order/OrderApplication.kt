package commerce.order

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import java.time.Clock
import java.time.Duration
import java.time.Instant

@ConfigurationProperties("commerce")
data class CommerceProps(
    val couponBaseUrl: String,
    val payLimit: Duration,
    val reconcileAfter: Duration,
    val manualReviewAfter: Duration,
    val jobsEnabled: Boolean,
    val fakePgLatency: Duration = Duration.ZERO,
    /** outbox 릴레이 동시 작업자 수. SKIP LOCKED라 늘려도 같은 행을 두 번 보내지 않습니다. */
    val relayWorkers: Int = 1,
)

@SpringBootApplication
@EnableConfigurationProperties(CommerceProps::class)
class OrderApplication {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    @ConditionalOnMissingBean
    fun couponClient(props: CommerceProps): CouponClient = HttpCouponClient(props.couponBaseUrl)

    @Bean
    @ConditionalOnMissingBean
    fun paymentGateway(clock: Clock, props: CommerceProps): PaymentGateway = FakePaymentGateway(clock, props.fakePgLatency)
}

fun main(args: Array<String>) {
    runApplication<OrderApplication>(*args)
}

fun Instant.ts(): java.sql.Timestamp = java.sql.Timestamp.from(this)

/** 업무 규칙 위반. 컨트롤러가 상태 코드로 바꿉니다. */
class ApiException(val status: Int, val code: String) : RuntimeException(code)
