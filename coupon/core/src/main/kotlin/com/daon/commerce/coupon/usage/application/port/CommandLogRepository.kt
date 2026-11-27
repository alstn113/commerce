package com.daon.commerce.coupon.usage.application.port

import com.daon.commerce.coupon.usage.application.dto.CommandRecord
import com.daon.commerce.coupon.usage.application.dto.StoredUsageCommand
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import java.time.Instant

interface CommandLogRepository {
    fun find(
        usageId: String,
        sequence: Int,
    ): StoredUsageCommand?

    fun save(
        usageId: String,
        sequence: Int,
        command: String,
        requestHash: String,
        result: UsageCommandResult,
        now: Instant,
    )

    fun list(usageId: String): List<CommandRecord>

    fun purgeClosed(
        before: Instant,
        limit: Int,
    ): Int
}
