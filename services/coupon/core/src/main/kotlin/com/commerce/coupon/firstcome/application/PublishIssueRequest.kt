package com.commerce.coupon.firstcome.application

import com.commerce.coupon.firstcome.application.dto.PendingIssueRequest
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

@Service
class PublishIssueRequest(
    private val issueRequestPublisher: IssueRequestPublisher,
    private val issueRequestOutbox: IssueRequestOutbox,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(request: PendingIssueRequest) {
        issueRequestPublisher.publish(request.command)
        try {
            issueRequestOutbox.remove(request)
        } catch (exception: Exception) {
            log.warn(
                "Kafka에 접수된 선착순 쿠폰 요청을 Valkey에서 정리하지 못했습니다. templateId={} streamId={}",
                request.command.templateId,
                request.streamId,
                exception,
            )
        }
    }
}
