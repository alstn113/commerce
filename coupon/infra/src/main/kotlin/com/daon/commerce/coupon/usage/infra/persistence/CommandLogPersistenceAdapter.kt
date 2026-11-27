package com.daon.commerce.coupon.usage.infra.persistence

import com.daon.commerce.coupon.usage.application.dto.CommandRecord
import com.daon.commerce.coupon.usage.application.dto.StoredUsageCommand
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import com.daon.commerce.coupon.usage.application.dto.UsageReply
import com.daon.commerce.coupon.usage.application.port.CommandLogRepository
import com.daon.commerce.coupon.usage.infra.persistence.entity.CouponUsageCommandEntity
import com.daon.commerce.coupon.usage.infra.persistence.entity.CouponUsageCommandId
import com.daon.commerce.coupon.usage.infra.persistence.repository.CouponUsageCommandJpaRepository
import com.daon.commerce.coupon.usage.infra.persistence.repository.CouponUsageQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.Instant

@Repository
@Transactional
class CommandLogPersistenceAdapter(
    private val couponUsageCommandJpaRepository: CouponUsageCommandJpaRepository,
    private val couponUsageQueryRepository: CouponUsageQueryRepository,
    private val entityManager: EntityManager,
    private val objectMapper: ObjectMapper,
) : CommandLogRepository {
    override fun find(
        usageId: String,
        sequence: Int,
    ): StoredUsageCommand? {
        val commandId = CouponUsageCommandId(usageId = usageId, sequence = sequence)
        val command = couponUsageCommandJpaRepository.findByIdOrNull(commandId) ?: return null
        val reply = objectMapper.readValue(command.responseBody, UsageReply::class.java)
        return StoredUsageCommand(requestHash = command.requestHash, result = reply.toResult())
    }

    override fun save(
        usageId: String,
        sequence: Int,
        command: String,
        requestHash: String,
        result: UsageCommandResult,
        now: Instant,
    ) {
        entityManager.persist(
            CouponUsageCommandEntity(
                usageId = usageId,
                sequence = sequence,
                command = command,
                requestHash = requestHash,
                responseStatus = recordedStatusOf(result.outcome),
                responseBody = objectMapper.writeValueAsString(UsageReply.from(result)),
                createdAt = now,
            ),
        )
        entityManager.flush()
    }

    override fun list(usageId: String): List<CommandRecord> {
        return couponUsageCommandJpaRepository.findAllByUsageIdOrderBySequence(usageId).map { command ->
            CommandRecord(
                sequence = command.sequence,
                command = command.command,
                responseStatus = command.responseStatus,
            )
        }
    }

    override fun purgeClosed(
        before: Instant,
        limit: Int,
    ): Int {
        val usageIds = couponUsageQueryRepository.findClosedWithCommands(before = before, limit = limit)
        if (usageIds.isEmpty()) {
            return 0
        }
        couponUsageCommandJpaRepository.deleteAllByUsageIds(usageIds)
        return usageIds.size
    }

    companion object {
        private const val RECORDED_SUCCESS_STATUS = 200
        private const val RECORDED_FAILURE_STATUS = 422

        internal fun recordedStatusOf(outcome: UsageOutcome): Int {
            if (outcome.failure) {
                return RECORDED_FAILURE_STATUS
            }
            return RECORDED_SUCCESS_STATUS
        }
    }
}
