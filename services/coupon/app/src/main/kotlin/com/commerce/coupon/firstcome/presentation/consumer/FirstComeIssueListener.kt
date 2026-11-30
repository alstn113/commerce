package com.commerce.coupon.firstcome.presentation.consumer

import com.commerce.coupon.config.IssueRequestKafkaConfig
import com.commerce.coupon.config.WorkerOnly
import com.commerce.coupon.firstcome.application.IssueFirstComeService
import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.time.Instant

@Component
@WorkerOnly
class FirstComeIssueListener(
    private val issueFirstComeService: IssueFirstComeService,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(topics = [IssueRequestKafkaConfig.ISSUE_REQUESTS_TOPIC], concurrency = "3")
    fun on(record: ConsumerRecord<String, String>, acknowledgment: Acknowledgment) {
        val message = objectMapper.readTree(record.value())
        require(message.path("schemaVersion").asInt(NO_SCHEMA_VERSION) == SUPPORTED_SCHEMA_VERSION) {
            "issue request schemaVersion is not supported"
        }
        require(message.path("templateId").isNumber && message.path("userId").isNumber) { "bad issue request" }
        val command =
            IssueFirstComeCommand(
                templateId = message["templateId"].asLong(),
                userId = message["userId"].asLong(),
                requestedAt = Instant.parse(message.required("requestedAt").asText()),
            )
        issueFirstComeService(command)
        acknowledgment.acknowledge()
    }

    companion object {
        const val SUPPORTED_SCHEMA_VERSION = 1
        private const val NO_SCHEMA_VERSION = 0
    }
}
