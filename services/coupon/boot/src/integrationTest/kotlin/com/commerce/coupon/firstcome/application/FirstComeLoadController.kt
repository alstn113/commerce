package com.commerce.coupon.firstcome.application

import com.commerce.coupon.common.presentation.api.CurrentUserId
import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Clock

@TestConfiguration(proxyBeanMethods = false)
@RestController
class FirstComeLoadController(private val issueFirstComeService: IssueFirstComeService, private val clock: Clock) {
    @PostMapping("/api/v1/coupon-templates/{templateId}/entries/direct")
    fun issue(@CurrentUserId userId: Long, @PathVariable templateId: Long): ResponseEntity<Void> {
        issueFirstComeService(IssueFirstComeCommand(templateId, userId, clock.instant()))
        // 재고가 충분한 비교 전용이다. 실제 발급 여부는 DB에서 별도로 검증한다.
        return ResponseEntity.ok().build()
    }
}
