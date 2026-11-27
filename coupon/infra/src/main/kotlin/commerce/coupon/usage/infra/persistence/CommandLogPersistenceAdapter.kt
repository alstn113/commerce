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
    private val commands: CouponUsageCommandJpaRepository,
    private val usageQueries: CouponUsageQueryRepository,
    private val entityManager: EntityManager,
    private val json: ObjectMapper,
) : CommandLogRepository {
    override fun find(
        usageId: String,
        seq: Int,
    ): StoredUsageCommand? {
        val command = commands.findByIdOrNull(CouponUsageCommandId(usageId, seq)) ?: return null
        val result = json.readValue(command.responseBody, StoredUsageReplyBody::class.java).toResult()
        check(StoredUsageReplyBody.responseStatusOf(result.outcome) == command.responseStatus) { "stored status mismatch $usageId/$seq" }
        return StoredUsageCommand(command.requestHash, result)
    }

    override fun save(
        usageId: String,
        seq: Int,
        command: String,
        requestHash: String,
        result: UsageCommandResult,
        now: Instant,
    ) {
        entityManager.persist(
            CouponUsageCommandEntity(
                usageId = usageId,
                seq = seq,
                command = command,
                requestHash = requestHash,
                responseStatus = StoredUsageReplyBody.responseStatusOf(result.outcome),
                responseBody = json.writeValueAsString(StoredUsageReplyBody.from(result)),
                createdAt = now,
            ),
        )
        entityManager.flush()
    }

    override fun list(usageId: String): List<CommandRecord> =
        commands.findAllByUsageIdOrderBySeq(usageId).map { command ->
            CommandRecord(command.seq, command.command, command.responseStatus)
        }

    override fun purgeClosed(
        before: Instant,
        limit: Int,
    ): Int {
        val usageIds = usageQueries.findClosedWithCommands(before, limit)
        if (usageIds.isEmpty()) {
            return 0
        }
        commands.deleteAllByUsageIds(usageIds)
        return usageIds.size
    }
}
