package com.commerce.coupon

import com.commerce.coupon.usage.infra.kafka.KafkaUsageResultPublisher
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

@TestConfiguration
class TestBeans {
    @Bean
    @Primary
    fun testUsageResultPublisher(kafkaUsageResultPublisher: KafkaUsageResultPublisher): FaultyUsageResultPublisher {
        return FaultyUsageResultPublisher(kafkaUsageResultPublisher)
    }
}
