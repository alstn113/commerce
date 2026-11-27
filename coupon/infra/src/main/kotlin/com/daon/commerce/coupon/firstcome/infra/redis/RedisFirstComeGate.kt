package com.daon.commerce.coupon.firstcome.infra.redis

import com.daon.commerce.coupon.common.application.port.FirstComeGatePort
import com.daon.commerce.coupon.common.application.port.FirstComeGatePort.Entry
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class RedisFirstComeGate(private val stringRedisTemplate: StringRedisTemplate) : FirstComeGatePort {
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
        if (!until.isAfter(Instant.now())) {
            return
        }
        val limitValue =
            if (waitingRoom) {
                "$maxIssueCount$WAITING_ROOM_SUFFIX"
            } else {
                maxIssueCount.toString()
            }
        val keys = listOf(limitKey(templateId), entriesKey(templateId), takenCountKey(templateId))
        val scriptArguments =
            listOf(limitValue, until.toEpochMilli().toString()) + takenUserIds.map { userId -> userId.toString() }
        stringRedisTemplate.execute(openScript, keys, *scriptArguments.toTypedArray())
    }

    override fun isOpen(templateId: Long): Boolean {
        if (stringRedisTemplate.hasKey(limitKey(templateId)) != true) {
            return false
        }
        val takenCount = stringRedisTemplate.opsForValue().get(takenCountKey(templateId))?.toLong() ?: return false
        return takenCount == 0L || stringRedisTemplate.hasKey(entriesKey(templateId)) == true
    }

    override fun enter(
        templateId: Long,
        userId: Long,
        now: Instant,
    ): Entry {
        val reply =
            stringRedisTemplate.execute(
                enterScript,
                listOf(
                    limitKey(templateId),
                    entriesKey(templateId),
                    takenCountKey(templateId),
                    passesKey(templateId),
                ),
                userId.toString(),
                now.toEpochMilli().toString(),
            )
        return when (reply) {
            "WON" -> Entry.WON
            "NOT_ADMITTED" -> Entry.NOT_ADMITTED
            "ALREADY" -> Entry.ALREADY
            "SOLD_OUT" -> Entry.SOLD_OUT
            else -> Entry.NOT_FIRST_COME
        }
    }

    private fun limitKey(templateId: Long): String {
        return "coupon:first-come:{$templateId}:max"
    }

    private fun entriesKey(templateId: Long): String {
        return "coupon:first-come:{$templateId}:entries"
    }

    private fun takenCountKey(templateId: Long): String {
        return "coupon:first-come:{$templateId}:count"
    }

    private fun passesKey(templateId: Long): String {
        return "coupon:first-come:{$templateId}:passes"
    }

    companion object {
        private const val WAITING_ROOM_SUFFIX = "|1"
    }
}
