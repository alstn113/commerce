package com.daon.commerce.coupon.common.application.port

import java.time.Instant

interface FirstComeGatePort {
    enum class Entry { WON, ALREADY, SOLD_OUT, NOT_FIRST_COME, NOT_ADMITTED }

    fun open(
        templateId: Long,
        maxIssueCount: Int,
        until: Instant,
        takenUserIds: List<Long> = emptyList(),
        waitingRoom: Boolean = false,
    )

    fun isOpen(templateId: Long): Boolean

    fun enter(
        templateId: Long,
        userId: Long,
        now: Instant,
    ): Entry
}
