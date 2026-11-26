package commerce.coupon.infra.kafka

import com.fasterxml.jackson.databind.ObjectMapper
import commerce.coupon.application.IssueRequest
import commerce.coupon.application.IssueRequestPort
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import java.util.concurrent.TimeUnit

const val ISSUE_REQUESTS_TOPIC = "coupon-issue-requests"

/** 키 = 템플릿 ID: 한 템플릿의 발급은 한 파티션에서 차례로 처리됩니다(통계 행 잠금 경합 없음). 브로커 확인(acks=all)을 받아야 반환. */
@Component
class KafkaIssueRequestPublisher(private val kafka: KafkaTemplate<String, String>, private val json: ObjectMapper) : IssueRequestPort {
    override fun publish(r: IssueRequest) {
        val body = json.writeValueAsString(mapOf("templateId" to r.templateId, "userId" to r.userId, "requestedAt" to r.requestedAt.toString()))
        kafka.send(ISSUE_REQUESTS_TOPIC, r.templateId.toString(), body).get(3, TimeUnit.SECONDS)
    }
}
