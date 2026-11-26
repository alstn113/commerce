package commerce.order

import commerce.order.application.PaymentPolicy
import commerce.order.infra.coupon.CouponHttp
import commerce.order.infra.coupon.RestCouponHttp
import commerce.order.infra.kafka.ORDER_EVENTS_TOPIC
import commerce.order.infra.toss.FakeTossPayments
import commerce.order.infra.toss.TossPaymentsClient
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.kafka.config.TopicBuilder
import java.time.Clock
import java.time.Duration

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
    /** "redis"면 Redis 재고 게이트, 비우면 끔 */
    val stockGate: String = "",
)

/** 조립: 설정 값을 정책·어댑터로 바꿔 끼웁니다. */
@SpringBootApplication
@EnableConfigurationProperties(CommerceProps::class)
class OrderApplication {
    @Bean @ConditionalOnMissingBean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    fun paymentPolicy(p: CommerceProps) = PaymentPolicy(p.payLimit, p.reconcileAfter, p.manualReviewAfter)

    @Bean @ConditionalOnMissingBean
    fun couponHttp(p: CommerceProps): CouponHttp = RestCouponHttp(p.couponBaseUrl)

    /** 실제 토스 HTTP 클라이언트가 생기면 이 빈만 바꿉니다(사가는 PaymentGatewayPort만 앎). */
    @Bean @ConditionalOnMissingBean
    fun tossPayments(clock: Clock, p: CommerceProps): TossPaymentsClient = FakeTossPayments(clock, p.fakePgLatency)

    /** 재고 게이트(로드맵 2단계). `commerce.stock-gate=redis`일 때만 Redis, 아니면 모두 통과. */
    @Bean
    fun stockGate(p: CommerceProps, redis: org.springframework.beans.factory.ObjectProvider<org.springframework.data.redis.core.StringRedisTemplate>): commerce.order.application.StockGatePort =
        if (p.stockGate == "redis") commerce.order.infra.redis.RedisStockGate(redis.getObject()) else commerce.order.infra.redis.NoStockGate()

    /** 파티션 3개: 키 = orderId라 주문별 순서는 파티션 안에서 지켜지고, 소비자는 최대 3개까지 나눠 읽습니다. */
    @Bean
    fun orderEventsTopic(): NewTopic = TopicBuilder.name(ORDER_EVENTS_TOPIC).partitions(3).replicas(1).build()
}

fun main(args: Array<String>) {
    runApplication<OrderApplication>(*args)
}
