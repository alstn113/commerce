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
            local limit, waitingRoomFlag = string.match(limitValue, '^(%d+)|?(%d?)$')
            local takenCount = redis.call('GET', KEYS[3])
            if not takenCount then return 'NONE' end
            if tonumber(takenCount) > 0 and redis.call('EXISTS', KEYS[2]) == 0 then return 'NONE' end
            if redis.call('HEXISTS', KEYS[2], ARGV[1]) == 1 then return 'ALREADY' end
            if waitingRoomFlag == '1' then
                local passExpiresAt = redis.call('HGET', KEYS[4], ARGV[1])
                local redisTime = redis.call('TIME')
                local now = tonumber(redisTime[1]) * 1000 + math.floor(tonumber(redisTime[2]) / 1000)
                if not passExpiresAt or tonumber(passExpiresAt) <= now then return 'NOT_ADMITTED' end
            end
            if tonumber(takenCount) >= tonumber(limit) then return 'SOLD_OUT' end
            redis.call('INCR', KEYS[3])
            redis.call('HSET', KEYS[2], ARGV[1], ARGV[2])
            if waitingRoomFlag == '1' then redis.call('HDEL', KEYS[4], ARGV[1]) end
            local eventExpiresAt = redis.call('PEXPIRETIME', KEYS[1])
            if eventExpiresAt > 0 and redis.call('PTTL', KEYS[2]) == -1 then
                redis.call('PEXPIREAT', KEYS[2], eventExpiresAt)
            end
            return 'WON'
            """.trimIndent(),
            String::class.java,
        )

    private val openScript =
        DefaultRedisScript(
            """
            local takenCount = redis.call('GET', KEYS[3])
            local hasLimit = redis.call('EXISTS', KEYS[1]) == 1
            local hasEntries = redis.call('EXISTS', KEYS[2]) == 1
            if hasLimit and takenCount and (tonumber(takenCount) == 0 or hasEntries) then return 0 end
            redis.call('DEL', KEYS[2], KEYS[3])
            local restoredCount = 0
            for argumentIndex = 3, #ARGV do
                redis.call('HSET', KEYS[2], ARGV[argumentIndex], '0')
                restoredCount = restoredCount + 1
            end
            redis.call('SET', KEYS[3], restoredCount)
            redis.call('SET', KEYS[1], ARGV[1])
            for keyIndex = 1, 3 do
                redis.call('PEXPIREAT', KEYS[keyIndex], ARGV[2])
            end
            return 1
            """.trimIndent(),
            Long::class.java,
        )

    override fun open(
        templateId: Long,
        maxIssueCount: Int,
        until: Instant,
        takenUserIds: List<Long>,
        waitingRoom: Boolean,
    ) {
        if (!until.isAfter(clock.instant())) {
            return
        }
        val limitValue =
            if (waitingRoom) {
                "$maxIssueCount$WAITING_ROOM_SUFFIX"
            } else {
                maxIssueCount.toString()
            }
        val keys =
            listOf(
                FirstComeRedisKeys.limit(templateId),
                FirstComeRedisKeys.entries(templateId),
                FirstComeRedisKeys.takenCount(templateId),
            )
        val scriptArguments =
            listOf(limitValue, until.toEpochMilli().toString()) + takenUserIds.map { userId -> userId.toString() }
        stringRedisTemplate.execute(openScript, keys, *scriptArguments.toTypedArray())
    }

    override fun isOpen(templateId: Long): Boolean {
        if (stringRedisTemplate.hasKey(FirstComeRedisKeys.limit(templateId)) != true) {
            return false
        }
        val takenCount =
            stringRedisTemplate.opsForValue().get(FirstComeRedisKeys.takenCount(templateId))?.toLong() ?: return false
        return takenCount == 0L || stringRedisTemplate.hasKey(FirstComeRedisKeys.entries(templateId)) == true
    }

    override fun enter(templateId: Long, userId: Long, now: Instant): Decision {
        val reply =
            stringRedisTemplate.execute(
                enterScript,
                listOf(
                    FirstComeRedisKeys.limit(templateId),
                    FirstComeRedisKeys.entries(templateId),
                    FirstComeRedisKeys.takenCount(templateId),
                    FirstComeRedisKeys.passes(templateId),
                ),
                userId.toString(),
                now.toEpochMilli().toString(),
            )
        return when (reply) {
            "WON" -> Decision.SLOT_CLAIMED
            "NOT_ADMITTED" -> Decision.NOT_ADMITTED
            "ALREADY" -> Decision.SLOT_ALREADY_CLAIMED
            "SOLD_OUT" -> Decision.SOLD_OUT
            else -> Decision.NOT_FIRST_COME
        }
    }

    companion object {
        private const val WAITING_ROOM_SUFFIX = "|1"
    }
}
