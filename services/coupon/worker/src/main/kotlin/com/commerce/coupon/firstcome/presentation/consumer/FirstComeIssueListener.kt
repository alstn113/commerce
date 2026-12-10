package com.commerce.coupon.firstcome.presentation.consumer

import com.commerce.coupon.firstcome.application.IssueFirstComeService
import com.commerce.coupon.firstcome.presentation.consumer.dto.IssueRequestMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

@Component
@ConditionalOnProperty(name = ["coupon.first-come-batch.enabled"], havingValue = "false", matchIfMissing = true)
class FirstComeIssueListener(
    private val issueFirstComeService: IssueFirstComeService,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [ISSUE_REQUESTS_TOPIC],
        groupId = ISSUE_REQUESTS_GROUP,
        concurrency = "3",
    )
    fun on(record: ConsumerRecord<String, String>, acknowledgment: Acknowledgment) {
        val message = objectMapper.readValue(record.value(), IssueRequestMessage::class.java)
        issueFirstComeService(message.toCommand())
        acknowledgment.acknowledge()
    }

    companion object {
        // worker는 infra를 보지 않아 발행 쪽 상수를 못 씀. 같은지는 IssueRequestTopicTest가 대조함
        const val ISSUE_REQUESTS_TOPIC = "coupon-issue-requests"
        const val ISSUE_REQUESTS_GROUP = "coupon-issuer"
    }
}
