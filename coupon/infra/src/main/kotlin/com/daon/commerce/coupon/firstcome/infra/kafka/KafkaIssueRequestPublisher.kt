package com.daon.commerce.coupon.firstcome.infra.kafka

import com.daon.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.daon.commerce.coupon.firstcome.application.port.IssueRequestPublishPort
import com.daon.commerce.coupon.firstcome.infra.kafka.dto.IssueRequestMessage
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.util.concurrent.TimeUnit

const val ISSUE_REQUESTS_TOPIC = "coupon-issue-requests"

@Component
class KafkaIssueRequestPublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    private val objectMapper: ObjectMapper,
) : IssueRequestPublishPort {
    override fun publish(command: IssueFirstComeCommand) {
        val body = objectMapper.writeValueAsString(IssueRequestMessage.from(command))
        kafkaTemplate
            .send(ISSUE_REQUESTS_TOPIC, command.templateId.toString(), body)
            .get(BROKER_ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    companion object {
        private const val BROKER_ACK_TIMEOUT_SECONDS = 3L
    }
}
