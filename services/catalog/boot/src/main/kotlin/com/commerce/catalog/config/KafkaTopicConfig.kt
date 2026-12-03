package com.commerce.catalog.config

import com.commerce.catalog.indexing.domain.ProductEventTopics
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
    fun productEventsDeadLetterTopic(): NewTopic {
        return TopicBuilder
            .name(ProductEventTopics.PRODUCT_EVENTS_DEAD_LETTER)
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun orderEventsRankingDeadLetterTopic(): NewTopic {
        return TopicBuilder
            .name(RankingKafkaConfig.ORDER_EVENTS_DEAD_LETTER_TOPIC)
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    companion object {
        private const val PARTITIONS = 3
    }
}
