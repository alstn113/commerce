package com.daon.commerce.coupon.usage.application

import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import com.daon.commerce.coupon.usage.application.port.CommandLogRepository
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.time.Clock

@Component
class UsageCommandHandler(
    private val commandLogRepository: CommandLogRepository,
    private val clock: Clock,
) {
    fun hash(vararg parts: Any?): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(parts.joinToString("|").toByteArray())
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    fun replay(
        usageId: String,
        sequence: Int,
        hash: String,
    ): UsageCommandResult? {
        val stored = commandLogRepository.find(usageId = usageId, sequence = sequence) ?: return null
        if (stored.requestHash != hash) {
            return UsageCommandResult(UsageOutcome.IDEMPOTENCY_MISMATCH)
        }
        return stored.result.copy(replayed = true)
    }

    fun record(
        usageId: String,
        sequence: Int,
        command: String,
        hash: String,
        result: UsageCommandResult,
    ): UsageCommandResult {
        commandLogRepository.save(
            usageId = usageId,
            sequence = sequence,
            command = command,
            requestHash = hash,
            result = result,
            now = clock.instant(),
        )
        return result
    }
}
