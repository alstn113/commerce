package com.commerce.order.config

import com.commerce.order.outbox.infra.kafka.ORDER_EVENTS_TOPIC
import com.commerce.order.outbox.infra.kafka.USAGE_COMMANDS_TOPIC
import com.commerce.order.payment.presentation.consumer.CouponReplyListener
import com.commerce.order.product.infra.kafka.PRODUCT_EVENTS_TOPIC
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.kafka.config.TopicBuilder

// 왜: 운영 토픽(파티션·복제·보존)은 IaC가 만들고 앱은 만들지 않음. 이 설정은 단일 브로커인 로컬·시험용
@Configuration(proxyBeanMethods = false)
@Profile("local", "test")
class KafkaTopicConfig {
    @Bean
    fun orderEventsTopic(): NewTopic {
        return TopicBuilder
            .name(ORDER_EVENTS_TOPIC)
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun productEventsTopic(): NewTopic {
        return TopicBuilder
            .name(PRODUCT_EVENTS_TOPIC)
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun usageCommandsTopic(): NewTopic {
        return TopicBuilder
            .name(USAGE_COMMANDS_TOPIC)
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun usageResultsDeadLetterTopic(): NewTopic {
        return TopicBuilder
            .name("${CouponReplyListener.USAGE_RESULTS_TOPIC}${UsageKafkaConfig.DEAD_LETTER_SUFFIX}")
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    companion object {
        private const val PARTITIONS = 3
    }
}
