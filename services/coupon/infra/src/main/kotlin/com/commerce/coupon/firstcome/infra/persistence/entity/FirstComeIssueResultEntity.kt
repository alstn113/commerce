package com.commerce.coupon.firstcome.infra.persistence.entity

import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import com.commerce.coupon.firstcome.domain.FirstComeIssueResultStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "first_come_issue_results")
@IdClass(FirstComeIssueResultId::class)
class FirstComeIssueResultEntity(
    @Id
    var templateId: Long,
    @Id
    var userId: Long,
    @Enumerated(EnumType.STRING)
    var status: FirstComeIssueResultStatus,
    var userCouponId: Long?,
    var decidedAt: Instant,
) {
    fun toResult(): FirstComeIssueResult {
        return FirstComeIssueResult(status = status, userCouponId = userCouponId)
    }
}
