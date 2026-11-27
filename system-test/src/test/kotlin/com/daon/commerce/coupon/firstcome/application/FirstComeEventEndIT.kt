package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.common.application.dto.FirstComeEvent
import com.daon.commerce.coupon.common.application.port.TemplateRepository
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class FirstComeEventEndIT : AbstractIntegrationTest() {
    private fun openEvents(now: Instant): List<FirstComeEvent> {
        return Env.couponApp.getBean(TemplateRepository::class.java).openFirstComeEvents(now)
    }

    @Test
    fun `선착순 이벤트는 생성 시각에서 유효 일수에 하루를 더한 시각 직전까지 열려 있고 그 시각부터 닫힌다`() {
        val templateId = template(maxIssue = 5, validDays = 2, firstCome = true)
        val end = TestClock.instant().plus(Duration.ofDays(3))

        val event = openEvents(end.minusMillis(1)).single()
        event.templateId shouldBe templateId
        event.until shouldBe end
        openEvents(end).shouldBeEmpty()
    }
}
