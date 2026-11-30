package com.commerce.system.support

import com.commerce.order.config.CommerceProperties
import com.commerce.order.outbox.infra.coupon.RestCouponClient
import com.commerce.order.outbox.infra.kafka.KafkaCouponCommandPublisher
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.time.Clock

@TestConfiguration
class TestBeans {
    @Bean
    @Primary
    fun testCouponCommandPublisher(
        kafkaCouponCommandPublisher: KafkaCouponCommandPublisher,
    ): FaultyCouponCommandPublisher {
        return FaultyCouponCommandPublisher(kafkaCouponCommandPublisher)
    }

    @Bean
    @Primary
    fun testClock(): Clock {
        return TestClock
    }

    @Bean
    @Primary
    fun testCouponClient(commerceProperties: CommerceProperties): FaultyCouponClient {
        return FaultyCouponClient(
            RestCouponClient(
                baseUrl = commerceProperties.couponBaseUrl,
                internalServiceToken = commerceProperties.internalServiceToken,
            ),
        )
    }

    @Bean
    @Primary
    fun testTossPayments(): FaultyTossPayments {
        return FaultyTossPayments(TestClock)
    }
}
