package commerce.system.support

import commerce.order.CommerceProps
import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.infra.kafka.*
import commerce.order.presentation.*
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.time.Clock

@TestConfiguration
class TestBeans {
    @Bean @Primary fun testEventPublisher(kafka: KafkaEventPublisher) = FaultyEventPublisher(kafka)
    @Bean @Primary fun testClock(): Clock = TestClock
    @Bean @Primary fun testCouponHttp(props: CommerceProps) = FaultyCouponHttp(RestCouponHttp(props.couponBaseUrl))
    @Bean @Primary fun testTossPayments() = FakeTossPayments(TestClock)
}
