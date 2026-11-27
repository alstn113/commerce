package commerce.coupon.usage.infra.persistence

import commerce.coupon.usage.application.dto.CommandRecord
import commerce.coupon.usage.application.dto.StoredUsageCommand
import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.port.CommandLogRepository
import commerce.coupon.usage.infra.persistence.dto.StoredUsageReplyBody
import commerce.coupon.usage.infra.persistence.entity.CouponUsageCommandEntity
import commerce.coupon.usage.infra.persistence.entity.CouponUsageCommandId
import commerce.coupon.usage.infra.persistence.repository.CouponUsageCommandJpaRepository
import commerce.coupon.usage.infra.persistence.repository.CouponUsageQueryRepository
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
        val result = objectMapper.readValue(command.responseBody, StoredUsageReplyBody::class.java).toResult()
        check(StoredUsageReplyBody.responseStatusOf(result.outcome) == command.responseStatus) {
            "stored status mismatch $usageId/$sequence"
        }
        return StoredUsageCommand(requestHash = command.requestHash, result = result)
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
                responseStatus = StoredUsageReplyBody.responseStatusOf(result.outcome),
                responseBody = objectMapper.writeValueAsString(StoredUsageReplyBody.from(result)),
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
}
