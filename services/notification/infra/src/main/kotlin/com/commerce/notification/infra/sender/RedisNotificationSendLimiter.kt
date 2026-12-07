package com.commerce.notification.infra.sender

import com.commerce.notification.application.NotificationSendLimiter
import org.springframework.core.io.ClassPathResource
import org.springframework.dao.DataAccessException
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import java.time.Duration
import java.util.UUID

class RedisNotificationSendLimiter(private val redis: StringRedisTemplate, private val limitPerSecond: Int) :
    NotificationSendLimiter {
    init {
        require(limitPerSecond > 0) { "발송 한도는 초당 1건 이상이어야 합니다" }
    }

    private val script = DefaultRedisScript<Long>().apply {
        setLocation(ClassPathResource("notification/send-rate-limit.lua"))
        resultType = Long::class.javaObjectType
    }

    override fun reserveOrRetryAfter(): Duration? {
        val millis = try {
            redis.execute(script, listOf(KEY), limitPerSecond.toString(), UUID.randomUUID().toString())
        } catch (ignored: DataAccessException) {
            null
        }
        return when (millis) {
            null -> Duration.ofSeconds(1)
            0L -> null
            else -> Duration.ofMillis(millis)
        }
    }

    private companion object {
        const val KEY = "notification:provider:send-window"
    }
}
