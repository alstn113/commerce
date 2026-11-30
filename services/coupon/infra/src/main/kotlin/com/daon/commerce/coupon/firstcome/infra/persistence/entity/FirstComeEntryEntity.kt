package com.daon.commerce.coupon.firstcome.infra.persistence.entity

import com.daon.commerce.coupon.firstcome.application.dto.FirstComeResult
import com.daon.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.daon.commerce.coupon.firstcome.domain.FirstComeEntryStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "first_come_entries")
@IdClass(FirstComeEntryId::class)
class FirstComeEntryEntity(
    @Id
    var templateId: Long,
    @Id
    var userId: Long,
    @Enumerated(EnumType.STRING)
    var status: FirstComeEntryStatus,
    var userCouponId: Long?,
    var decidedAt: Instant?,
    var acceptedAt: Instant?,
    var republishCount: Int,
    var nextAttemptAt: Instant?,
) {
    fun toResult(): FirstComeResult {
        return FirstComeResult(status = status, userCouponId = userCouponId)
    }

    fun toIssueCommand(): IssueFirstComeCommand {
        return IssueFirstComeCommand(
            templateId = templateId,
            userId = userId,
            requestedAt = checkNotNull(acceptedAt) { "first-come entry $templateId/$userId has no accepted_at" },
        )
    }
}
