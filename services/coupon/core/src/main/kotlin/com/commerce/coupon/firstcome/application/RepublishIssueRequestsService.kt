package com.commerce.coupon.firstcome.application

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Duration

@Service
class RepublishIssueRequestsService(
    private val issueRequestOutbox: IssueRequestOutbox,
    private val publishIssueRequest: PublishIssueRequest,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(grace: Duration) {
        for (request in issueRequestOutbox.pendingOlderThan(grace, BATCH_SIZE)) {
            try {
                publishIssueRequest(request)
            } catch (exception: Exception) {
                log.warn("선착순 쿠폰 요청 재발행을 다음 배치로 미룹니다. templateId={}", request.command.templateId, exception)
                return
            }
        }
    }

    companion object {
        private const val BATCH_SIZE = 100
    }
}
