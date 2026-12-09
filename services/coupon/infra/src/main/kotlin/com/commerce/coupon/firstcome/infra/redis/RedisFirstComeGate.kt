package com.commerce.coupon.firstcome.infra.redis

import com.commerce.coupon.common.application.FirstComeGate
import com.commerce.coupon.common.application.FirstComeGate.Decision
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

@Component
class RedisFirstComeGate(private val stringRedisTemplate: StringRedisTemplate, private val clock: Clock) :
    FirstComeGate {
    private val enterScript =
        DefaultRedisScript(
            """
            local limitValue = redis.call('GET', KEYS[1])
            if not limitValue then return 'NONE' end
            -- 기존 행사 키의 숫자 뒤에 붙은 정책 값은 건너뜁니다.
            local limit = tonumber(string.match(limitValue, '^%d+'))
            if not limit then return 'NONE' end
            local countValue = redis.call('GET', KEYS[3])
            if not countValue then return 'NONE' end
            if countValue ~= '0' and not string.match(countValue, '^[1-9]%d*$') then
                return redis.error_reply('invalid first-come count')
            end
            local takenCount = tonumber(countValue)
            if takenCount > 0 and redis.call('EXISTS', KEYS[2]) == 0 then return 'NONE' end

            local entry = redis.call('HGET', KEYS[2], ARGV[1])
            if not entry and takenCount >= limit then return 'SOLD_OUT' end
            if entry then
                local pendingId, requestedAt = string.match(entry, '^(%d+%-%d+)|(%d+)$')
                if pendingId then
                    local item = redis.call('XRANGE', KEYS[4], pendingId, pendingId)
                    if #item > 0 and item[1][2][2] == ARGV[1] and item[1][2][4] == requestedAt then
                        return pendingId .. '|' .. requestedAt
                    end
                end
            end

            -- Stream 기록이 실패하면 자리를 내주지 않습니다.
            local requestId = redis.call('XADD', KEYS[4], '*', 'userId', ARGV[1], 'requestedAt', ARGV[2])
            local pending = requestId .. '|' .. ARGV[2]
            if not entry then
                redis.call('INCR', KEYS[3])
            end
            redis.call('HSET', KEYS[2], ARGV[1], pending)
            local eventExpiresAt = redis.call('PEXPIRETIME', KEYS[1])
            if eventExpiresAt > 0 and redis.call('PTTL', KEYS[2]) == -1 then
                redis.call('PEXPIREAT', KEYS[2], eventExpiresAt)
            end
            return pending
            """.trimIndent(),
            String::class.java,
        )

    private val availabilityScript =
        DefaultRedisScript(
            """
            local limit = string.match(redis.call('GET', KEYS[1]) or '', '^%d+')
            local takenCount = tonumber(redis.call('GET', KEYS[3]))
            if not limit or not takenCount then return -1 end
            if takenCount > 0 and redis.call('EXISTS', KEYS[2]) == 0 then return -1 end
            return math.max(0, tonumber(limit) - takenCount)
            """.trimIndent(),
            Long::class.java,
        )

    private val openScript =
        DefaultRedisScript(
            """
            local takenCount = redis.call('GET', KEYS[3])
            local hasLimit = redis.call('EXISTS', KEYS[1]) == 1
            local hasEntries = redis.call('EXISTS', KEYS[2]) == 1
            if hasLimit or takenCount or hasEntries then return 0 end
            redis.call('SET', KEYS[3], 0)
            redis.call('SET', KEYS[1], ARGV[1])
            for keyIndex = 1, 3 do
                redis.call('PEXPIREAT', KEYS[keyIndex], ARGV[2])
            end
            return 1
            """.trimIndent(),
            Long::class.java,
        )

    override fun open(templateId: Long, maxIssueCount: Int, until: Instant) {
        if (!until.isAfter(clock.instant())) {
            return
        }
        val scriptArguments =
            listOf(maxIssueCount.toString(), until.toEpochMilli().toString())
        stringRedisTemplate.execute(openScript, eventKeys(templateId), *scriptArguments.toTypedArray())
    }

    override fun remainingSlots(templateId: Long): Int? {
        val remaining = checkNotNull(stringRedisTemplate.execute(availabilityScript, eventKeys(templateId)))
        return if (remaining < 0) null else remaining.toInt()
    }

    override fun enter(templateId: Long, userId: Long, now: Instant): Decision {
        val reply = checkNotNull(
            stringRedisTemplate.execute(
                enterScript,
                eventKeys(templateId) + FirstComeRedisKeys.issueRequests(templateId),
                userId.toString(),
                now.toEpochMilli().toString(),
            ),
        )
        return when (reply) {
            "SOLD_OUT" -> Decision.SoldOut

            "NONE" -> Decision.NotFirstCome

            else -> {
                val (streamId, requestedAt) = reply.split('|', limit = 2)
                Decision.Accepted(streamId, Instant.ofEpochMilli(requestedAt.toLong()))
            }
        }
    }

    private fun eventKeys(templateId: Long): List<String> {
        return listOf(
            FirstComeRedisKeys.limit(templateId),
            FirstComeRedisKeys.entries(templateId),
            FirstComeRedisKeys.takenCount(templateId),
        )
    }
}
