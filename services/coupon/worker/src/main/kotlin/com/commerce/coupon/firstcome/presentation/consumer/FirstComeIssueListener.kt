package com.commerce.coupon.firstcome.presentation.consumer

import com.commerce.coupon.firstcome.application.IssueFirstComeBatchService
import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.commerce.coupon.firstcome.presentation.consumer.dto.IssueRequestMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.listener.BatchListenerFailedException
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.ObjectMapper

@Component
class FirstComeIssueListener(
    private val issueFirstComeBatchService: IssueFirstComeBatchService,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [ISSUE_REQUESTS_TOPIC],
        groupId = ISSUE_REQUESTS_GROUP,
        concurrency = "3",
        batch = "true",
    )
    fun on(records: List<ConsumerRecord<String, String>>, acknowledgment: Acknowledgment) {
        for (batch in records.chunked(MAX_ISSUE_BATCH_SIZE)) {
            val commands = ArrayList<IssueFirstComeCommand>(batch.size)
            for (record in batch) {
                val command = try {
                    parse(record)
                } catch (exception: IllegalArgumentException) {
                    // 오류 처리기가 앞선 오프셋을 커밋하기 전에 정상 요청을 저장합니다.
                    issue(commands)
                    throw BatchListenerFailedException("잘못된 선착순 발급 메시지", exception, record)
                }
                commands.add(command)
            }
            issue(commands)
        }
        acknowledgment.acknowledge()
    }

    private fun parse(record: ConsumerRecord<String, String>): IssueFirstComeCommand {
        val value = requireNotNull(record.value())
        val message = try {
            objectMapper.readValue(value, IssueRequestMessage::class.java)
        } catch (exception: JacksonException) {
            throw IllegalArgumentException("선착순 발급 메시지를 읽을 수 없습니다.", exception)
        }
        require(message.templateId > 0 && message.userId > 0 && record.key() == message.templateId.toString()) {
            "선착순 발급 메시지의 식별자가 올바르지 않습니다."
        }
        return message.toCommand()
    }

    private fun issue(commands: List<IssueFirstComeCommand>) {
        for ((template, entries) in commands.groupBy { it.templateId }) {
            issueFirstComeBatchService(template, entries.map { it.userId })
        }
    }

    companion object {
        const val ISSUE_REQUESTS_TOPIC = "coupon-issue-requests"
        const val ISSUE_REQUESTS_GROUP = "coupon-issuer"
        const val MAX_ISSUE_BATCH_SIZE = 50
    }
}
