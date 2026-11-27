package com.daon.commerce.system.support

import com.daon.commerce.order.config.CommerceProperties
import com.daon.commerce.order.outbox.infra.coupon.RestCouponClient
import com.daon.commerce.order.outbox.infra.kafka.KafkaCouponCommandPublisher
import com.daon.commerce.order.outbox.infra.kafka.KafkaEventPublisher
import com.daon.commerce.order.product.infra.kafka.KafkaProductEventPublisher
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
    fun testProductEventPublisher(
        kafkaProductEventPublisher: KafkaProductEventPublisher,
    ): FaultyProductEventPublisher {
        return FaultyProductEventPublisher(kafkaProductEventPublisher)
    }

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
