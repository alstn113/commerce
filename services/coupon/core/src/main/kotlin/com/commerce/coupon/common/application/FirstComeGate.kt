package com.commerce.coupon.common.application

import java.time.Instant

interface FirstComeGate {
    enum class Decision { SLOT_CLAIMED, SLOT_ALREADY_CLAIMED, SOLD_OUT, NOT_FIRST_COME }

    fun open(templateId: Long, maxIssueCount: Int, until: Instant)

    fun enter(templateId: Long, userId: Long, now: Instant): Decision
}
