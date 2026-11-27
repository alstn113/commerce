package com.daon.commerce.coupon.firstcome.infra.redis

import com.daon.commerce.coupon.firstcome.application.port.WaitingRoomPort
import com.daon.commerce.coupon.firstcome.application.port.WaitingRoomPort.Position
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class RedisWaitingRoom(private val stringRedisTemplate: StringRedisTemplate) : WaitingRoomPort {
    private val redisNowScript =
        """
        local redisTime = redis.call('TIME')
        local now = tonumber(redisTime[1]) * 1000 + math.floor(tonumber(redisTime[2]) / 1000)
        """.trimIndent()

    private val healthCheckScript =
        """
        local limitValue = redis.call('GET', KEYS[1])
        if not limitValue then return 'NONE' end
        local takenCount = redis.call('GET', KEYS[2])
        if not takenCount or (tonumber(takenCount) > 0 and redis.call('EXISTS', KEYS[7]) == 0) then
            return 'RECOVERING'
        end
        local limit, waitingRoomFlag = string.match(limitValue, '^(%d+)|?(%d?)$')
        """.trimIndent()

    private val positionHeaderScript =
        """
        if waitingRoomFlag ~= '1' then return 'NOQUEUE' end
        if tonumber(takenCount) >= tonumber(limit) then return 'SOLDOUT' end
        local passExpiresAt = redis.call('HGET', KEYS[4], ARGV[1])
        if passExpiresAt and now < tonumber(passExpiresAt) then return 'A' .. (tonumber(passExpiresAt) - now) end
        """.trimIndent()

    private val joinScript =
        DefaultRedisScript(
            joinLines(
                redisNowScript,
                healthCheckScript,
                positionHeaderScript,
                """
                if not redis.call('ZSCORE', KEYS[3], ARGV[1]) then
                    if redis.call('EXISTS', KEYS[6]) == 0 then
                        local lastEntry = redis.call('ZRANGE', KEYS[3], -1, -1, 'WITHSCORES')
                        redis.call('SET', KEYS[6], lastEntry[2] or 0)
                    end
                    redis.call('ZADD', KEYS[3], redis.call('INCR', KEYS[6]), ARGV[1])
                end
                local eventExpiresAt = redis.call('PEXPIRETIME', KEYS[1])
                if eventExpiresAt > 0 then
                    for _, key in ipairs({KEYS[3], KEYS[6]}) do
                        if redis.call('PTTL', key) == -1 then redis.call('PEXPIREAT', key, eventExpiresAt) end
                    end
                end
                return 'W' .. redis.call('ZRANK', KEYS[3], ARGV[1])
                """.trimIndent(),
            ),
            String::class.java,
        )

    private val positionScript =
        DefaultRedisScript(
            joinLines(
                redisNowScript,
                healthCheckScript,
                positionHeaderScript,
                """
                local rank = redis.call('ZRANK', KEYS[3], ARGV[1])
                if not rank then return 'NONE' end
                return 'W' .. rank
                """.trimIndent(),
            ),
            String::class.java,
        )

    private val admitScript =
        DefaultRedisScript(
            joinLines(
                redisNowScript,
                healthCheckScript
                    .replace("return 'NONE'", "return 0")
                    .replace("return 'RECOVERING'", "return 0"),
                """
                if not redis.call('SET', KEYS[5], '1', 'NX', 'PX', 1000) then return 0 end
                local remaining = tonumber(limit) - tonumber(takenCount)
                if remaining <= 0 then return 0 end
                local popped = redis.call('ZPOPMIN', KEYS[3], math.min(tonumber(ARGV[1]), remaining))
                local eventExpiresAt = redis.call('PEXPIRETIME', KEYS[1])
                local passExpiresAt = now + tonumber(ARGV[2])
                if eventExpiresAt > 0 and eventExpiresAt < passExpiresAt then passExpiresAt = eventExpiresAt end
                local admittedCount = 0
                for poppedIndex = 1, #popped, 2 do
                    redis.call('HSET', KEYS[4], popped[poppedIndex], passExpiresAt)
                    redis.call('HPEXPIREAT', KEYS[4], passExpiresAt, 'FIELDS', 1, popped[poppedIndex])
                    admittedCount = admittedCount + 1
                end
                if admittedCount > 0 and eventExpiresAt > 0 and redis.call('PTTL', KEYS[4]) == -1 then
                    redis.call('PEXPIREAT', KEYS[4], eventExpiresAt)
                end
                return admittedCount
                """.trimIndent(),
            ),
            Long::class.java,
        )

    override fun join(
        templateId: Long,
        userId: Long,
    ): Position {
        val reply = stringRedisTemplate.execute(joinScript, keysOf(templateId), userId.toString())
        return parsePosition(reply)
    }

    override fun position(
        templateId: Long,
        userId: Long,
    ): Position {
        val reply = stringRedisTemplate.execute(positionScript, keysOf(templateId), userId.toString())
        return parsePosition(reply)
    }

    override fun admit(
        templateId: Long,
        maxAdmitCount: Int,
        passFor: Duration,
    ): Int {
        val admittedCount =
            stringRedisTemplate.execute(
                admitScript,
                keysOf(templateId),
                maxAdmitCount.toString(),
                passFor.toMillis().toString(),
            ) ?: 0L
        return admittedCount.toInt()
    }

    private fun joinLines(vararg scripts: String): String {
        return scripts.joinToString("\n")
    }

    private fun keysOf(templateId: Long): List<String> {
        return listOf(
            "coupon:first-come:{$templateId}:max",
            "coupon:first-come:{$templateId}:count",
            "coupon:first-come:{$templateId}:queue",
            "coupon:first-come:{$templateId}:passes",
            "coupon:first-come:{$templateId}:admit",
            "coupon:first-come:{$templateId}:seq",
            "coupon:first-come:{$templateId}:entries",
        )
    }

    private fun parsePosition(reply: String?): Position {
        if (reply == null) {
            return Position.None
        }
        return when {
            reply == "NONE" -> Position.None
            reply == "NOQUEUE" -> Position.NoQueue
            reply == "SOLDOUT" -> Position.SoldOut
            reply == "RECOVERING" -> Position.Recovering
            reply.startsWith(ADMITTED_PREFIX) -> Position.Admitted(reply.substring(1).toLong())
            reply.startsWith(WAITING_PREFIX) -> Position.Waiting(reply.substring(1).toLong())
            else -> Position.None
        }
    }

    companion object {
        private const val ADMITTED_PREFIX = "A"
        private const val WAITING_PREFIX = "W"
    }
}
