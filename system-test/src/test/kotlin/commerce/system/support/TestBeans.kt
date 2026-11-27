package commerce.system.support

import commerce.order.config.CommerceProperties
import commerce.order.outbox.infra.coupon.RestCouponHttp
import commerce.order.outbox.infra.kafka.KafkaEventPublisher
import commerce.order.payment.infra.tosspayments.FakeTossPayments
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.time.Clock

@TestConfiguration
class TestBeans {
    @Bean
    @Primary
    fun testEventPublisher(kafkaEventPublisher: KafkaEventPublisher): FaultyEventPublisher {
        return FaultyEventPublisher(kafkaEventPublisher)
    }

    @Bean
    @Primary
    fun testClock(): Clock {
        return TestClock
    }

    @Bean
    @Primary
    fun testCouponHttp(commerceProperties: CommerceProperties): FaultyCouponHttp {
        return FaultyCouponHttp(
            RestCouponHttp(
                baseUrl = commerceProperties.couponBaseUrl,
                internalServiceToken = commerceProperties.internalServiceToken,
            ),
        )
    }

    @Bean
    @Primary
    fun testTossPayments(): FakeTossPayments {
        return FakeTossPayments(TestClock)
    }
}
