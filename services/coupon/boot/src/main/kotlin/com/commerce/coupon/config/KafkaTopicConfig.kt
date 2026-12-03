package com.commerce.coupon.config

import com.commerce.coupon.firstcome.presentation.consumer.FirstComeIssueListener
import com.commerce.coupon.usage.infra.kafka.USAGE_RESULTS_TOPIC
import com.commerce.coupon.usage.presentation.consumer.UsageCommandListener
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
    fun usageCommandsTopic(): NewTopic {
        return TopicBuilder
            .name(UsageCommandListener.USAGE_COMMANDS_TOPIC)
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun usageCommandsDeadLetterTopic(): NewTopic {
        return TopicBuilder
            .name("${UsageCommandListener.USAGE_COMMANDS_TOPIC}${IssueRequestKafkaConfig.DEAD_LETTER_SUFFIX}")
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun usageResultsTopic(): NewTopic {
        return TopicBuilder
            .name(USAGE_RESULTS_TOPIC)
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun issueRequestsTopic(): NewTopic {
        return TopicBuilder
            .name(
                FirstComeIssueListener.ISSUE_REQUESTS_TOPIC,
            ).partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun issueRequestsDeadLetterTopic(): NewTopic {
        return TopicBuilder
            .name("${FirstComeIssueListener.ISSUE_REQUESTS_TOPIC}${IssueRequestKafkaConfig.DEAD_LETTER_SUFFIX}")
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    companion object {
        private const val PARTITIONS = 3
    }
}
