package com.commerce.coupon.common.application

import java.time.Instant

interface FirstComeGate {
    sealed interface Decision {
        data class Accepted(val streamId: String, val requestedAt: Instant) : Decision

        data object SoldOut : Decision

        data object NotFirstCome : Decision
    }

    fun open(templateId: Long, maxIssueCount: Int, until: Instant)

    fun remainingSlots(templateId: Long): Int?

    fun enter(templateId: Long, userId: Long, now: Instant): Decision
}
