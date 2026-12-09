package com.commerce.coupon.firstcome.infra.redis

import com.commerce.coupon.firstcome.application.IssueRequestOutbox
import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.commerce.coupon.firstcome.application.dto.PendingIssueRequest
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.data.domain.Range
import org.springframework.data.redis.connection.DataType
import org.springframework.data.redis.connection.Limit
import org.springframework.data.redis.core.ScanOptions
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

@Component
class RedisIssueRequestOutbox(private val redis: StringRedisTemplate) : IssueRequestOutbox {
    private val log = LoggerFactory.getLogger(javaClass)

    private val removeScript =
        DefaultRedisScript(
            """
            local item = redis.call('XRANGE', KEYS[1], ARGV[1], ARGV[1])
            if #item == 0 then return 0 end
            local fields = item[1][2]
            -- 비어 있던 Stream을 다시 만들면 메시지 ID가 같을 수 있습니다.
            if fields[2] ~= ARGV[2] or fields[4] ~= ARGV[3] then return 0 end
            redis.call('XDEL', KEYS[1], ARGV[1])
            if redis.call('XLEN', KEYS[1]) == 0 then
                redis.call('DEL', KEYS[1])
            end
            return 1
            """.trimIndent(),
            Long::class.java,
        )

    private val serverTimeScript =
        DefaultRedisScript(
            "local now = redis.call('TIME'); return now[1] * 1000 + math.floor(now[2] / 1000)",
            Long::class.java,
        )

    override fun pendingOlderThan(age: Duration, limit: Int): List<PendingIssueRequest> {
        val options = ScanOptions
            .scanOptions()
            .match("fc:{*}:issue-requests")
            .type(DataType.STREAM)
            .count(100)
            .build()
        val keys = redis.scan(options).use { it.asSequence().toSet() }
        if (keys.isEmpty()) {
            return emptyList()
        }
        val cutoff = checkNotNull(redis.execute(serverTimeScript, emptyList())) - age.toMillis()
        val range = Range.leftUnbounded(Range.Bound.inclusive(cutoff.toString()))
        return keys
            .asSequence()
            .flatMap { key -> readPending(key, range, limit) }
            .take(limit)
            .toList()
    }

    private fun readPending(key: String, range: Range<String>, limit: Int): List<PendingIssueRequest> {
        val templateId = key.substringAfter('{').substringBefore('}').toLongOrNull() ?: return emptyList()
        val records =
            try {
                redis.opsForStream<String, String>().range(key, range, Limit.limit().count(limit)).orEmpty()
            } catch (exception: DataAccessException) {
                log.warn("선착순 쿠폰 Stream을 읽지 못했습니다. templateId={}", templateId, exception)
                return emptyList()
            }
        return records.mapNotNull { record ->
            val userId = record.value["userId"]?.toLongOrNull()
            val requestedAt = record.value["requestedAt"]?.toLongOrNull()
            if (userId == null || requestedAt == null) {
                log.warn("선착순 쿠폰 발급 요청을 읽을 수 없습니다. templateId={} streamId={}", templateId, record.id)
                return@mapNotNull null
            }
            PendingIssueRequest(
                record.id.value,
                IssueFirstComeCommand(templateId, userId, Instant.ofEpochMilli(requestedAt)),
            )
        }
    }

    override fun remove(request: PendingIssueRequest) {
        val command = request.command
        redis.execute(
            removeScript,
            listOf(FirstComeRedisKeys.issueRequests(command.templateId)),
            request.streamId,
            command.userId.toString(),
            command.requestedAt.toEpochMilli().toString(),
        )
    }
}
