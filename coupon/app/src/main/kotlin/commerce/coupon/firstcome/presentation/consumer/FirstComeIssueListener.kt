package commerce.coupon.firstcome.presentation.consumer

import commerce.coupon.firstcome.application.IssueFirstComeService
import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.time.Instant

/** 선착순 발급 요청 소비자. DB에 커밋된 뒤에만 ack. 읽을 수 없는 메시지는 오류 처리기가 DLT로(설정). */
@Component
class FirstComeIssueListener(private val issue: IssueFirstComeService, private val json: ObjectMapper) {
    @KafkaListener(topics = ["coupon-issue-requests"], concurrency = "3")
    fun on(record: ConsumerRecord<String, String>, ack: Acknowledgment) {
        val n = json.readTree(record.value())
        require(n.path("templateId").isNumber && n.path("userId").isNumber) { "bad issue request" }
        issue(IssueFirstComeCommand(n["templateId"].asLong(), n["userId"].asLong(), Instant.parse(n.required("requestedAt").asText())))
        ack.acknowledge()
    }
}
