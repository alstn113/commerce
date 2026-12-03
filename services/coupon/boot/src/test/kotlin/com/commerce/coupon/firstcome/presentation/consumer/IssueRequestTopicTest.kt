package com.commerce.coupon.firstcome.presentation.consumer

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import com.commerce.coupon.firstcome.infra.kafka.ISSUE_REQUESTS_TOPIC as PUBLISHED_ISSUE_REQUESTS_TOPIC

class IssueRequestTopicTest {
    @Test
    fun `선착순 발급 요청은 발행하는 토픽과 소비하는 토픽이 같다`() {
        FirstComeIssueListener.ISSUE_REQUESTS_TOPIC shouldBe PUBLISHED_ISSUE_REQUESTS_TOPIC
    }
}
