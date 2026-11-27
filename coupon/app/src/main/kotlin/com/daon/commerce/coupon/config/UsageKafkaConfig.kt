package com.daon.commerce.coupon.config

import com.daon.commerce.coupon.usage.application.port.MessageSignerPort
import com.daon.commerce.coupon.usage.infra.kafka.HmacMessageSigner
import com.daon.commerce.coupon.usage.infra.kafka.USAGE_RESULTS_TOPIC
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder

@Configuration
class UsageKafkaConfig {
    @Bean
    fun usageCommandsTopic(): NewTopic {
        return TopicBuilder.name(USAGE_COMMANDS_TOPIC).partitions(PARTITIONS).replicas(1).build()
    }

    @Bean
    fun usageCommandsDeadLetterTopic(): NewTopic {
        return TopicBuilder
            .name("$USAGE_COMMANDS_TOPIC${IssueRequestKafkaConfig.DEAD_LETTER_SUFFIX}")
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun usageResultsTopic(): NewTopic {
        return TopicBuilder.name(USAGE_RESULTS_TOPIC).partitions(PARTITIONS).replicas(1).build()
    }

    @Bean
    fun messageSignerPort(internalServiceProperties: InternalServiceProperties): MessageSignerPort {
        return HmacMessageSigner(internalServiceProperties.internalServiceToken)
    }

    companion object {
        const val USAGE_COMMANDS_TOPIC = "coupon-usage-commands"
        private const val PARTITIONS = 3
    }
}
