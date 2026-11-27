package commerce.order.config

import commerce.order.outbox.infra.coupon.CouponHttp
import commerce.order.outbox.infra.coupon.RestCouponHttp
import commerce.order.outbox.infra.kafka.ORDER_EVENTS_TOPIC
import commerce.order.payment.application.PaymentPolicy
import commerce.order.payment.infra.toss.FakeTossPayments
import commerce.order.payment.infra.toss.TossPaymentsClient
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder
import java.time.Clock

/** 조립: 설정 값을 정책·어댑터로 바꿔 끼웁니다. */
@Configuration
@EnableConfigurationProperties(CommerceProps::class)
class OrderConfiguration {
    @Bean @ConditionalOnMissingBean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    fun paymentPolicy(p: CommerceProps) = PaymentPolicy(p.payLimit, p.reconcileAfter, p.manualReviewAfter)

    @Bean @ConditionalOnMissingBean
    fun couponHttp(p: CommerceProps): CouponHttp = RestCouponHttp(p.couponBaseUrl)

    /** 실제 토스 HTTP 클라이언트가 생기면 이 빈만 바꿉니다(사가는 PaymentGatewayPort만 앎). */
    @Bean @ConditionalOnMissingBean
    fun tossPayments(clock: Clock, p: CommerceProps): TossPaymentsClient = FakeTossPayments(clock, p.fakePgLatency)

    /** 파티션 3개: 키 = orderId라 주문별 순서는 파티션 안에서 지켜지고, 소비자는 최대 3개까지 나눠 읽습니다. */
    @Bean
    fun orderEventsTopic(): NewTopic = TopicBuilder.name(ORDER_EVENTS_TOPIC).partitions(3).replicas(1).build()
}
