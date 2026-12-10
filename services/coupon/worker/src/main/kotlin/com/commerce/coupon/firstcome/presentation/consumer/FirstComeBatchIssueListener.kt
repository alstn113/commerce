package com.commerce.coupon.firstcome.presentation.consumer

import com.commerce.coupon.firstcome.application.IssueFirstComeBatchService
import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.commerce.coupon.firstcome.presentation.consumer.dto.IssueRequestMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.listener.BatchListenerFailedException
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.ObjectMapper

@Component
@ConditionalOnProperty(name = ["coupon.first-come-batch.enabled"], havingValue = "true")
class FirstComeBatchIssueListener(
    private val issueFirstComeBatchService: IssueFirstComeBatchService,
    private val mapper: ObjectMapper,
    @param:Value("\${coupon.first-come-batch.size}") private val size: Int,
) {
    init {
        require(size in 1..200)
    }

    @KafkaListener(
        topics = [FirstComeIssueListener.ISSUE_REQUESTS_TOPIC],
        groupId = FirstComeIssueListener.ISSUE_REQUESTS_GROUP,
        concurrency = "3",
        batch = "true",
    )
    fun on(records: List<ConsumerRecord<String, String>>, acknowledgment: Acknowledgment) {
        for (slice in records.chunked(size)) {
            val commands = ArrayList<IssueFirstComeCommand>(slice.size)
            for (record in slice) {
                val command = try {
                    parse(record)
                } catch (exception: IllegalArgumentException) {
                    // 실패 레코드 앞의 오프셋이 커밋될 수 있으므로 먼저 정상 접두부를 저장합니다.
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
            mapper.readValue(value, IssueRequestMessage::class.java)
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
}
