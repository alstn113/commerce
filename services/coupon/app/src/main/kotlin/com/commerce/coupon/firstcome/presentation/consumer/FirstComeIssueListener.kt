package com.commerce.coupon.firstcome.presentation.consumer

import com.commerce.coupon.config.IssueRequestKafkaConfig
import com.commerce.coupon.config.WorkerOnly
import com.commerce.coupon.firstcome.application.IssueFirstComeService
import com.commerce.coupon.firstcome.presentation.consumer.dto.IssueRequestMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

@Component
@WorkerOnly
class FirstComeIssueListener(
    private val issueFirstComeService: IssueFirstComeService,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [IssueRequestKafkaConfig.ISSUE_REQUESTS_TOPIC],
        groupId = IssueRequestKafkaConfig.ISSUE_REQUESTS_GROUP,
        concurrency = "3",
    )
    fun on(record: ConsumerRecord<String, String>, acknowledgment: Acknowledgment) {
        val message = objectMapper.readValue(record.value(), IssueRequestMessage::class.java)
        issueFirstComeService(message.toCommand())
        acknowledgment.acknowledge()
    }
}
