package com.commerce.coupon.firstcome.infra.redis

import com.commerce.coupon.firstcome.application.FirstComeIssueResultCache
import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper
import java.time.Duration

@Component
class RedisFirstComeIssueResultCache(private val redis: StringRedisTemplate, private val objectMapper: ObjectMapper) :
    FirstComeIssueResultCache {
    override fun find(templateId: Long, userId: Long): FirstComeIssueResult? {
        val value = redis.opsForValue().get(FirstComeRedisKeys.result(templateId, userId)) ?: return null
        return objectMapper.readValue(value, FirstComeIssueResult::class.java)
    }

    override fun store(templateId: Long, userId: Long, result: FirstComeIssueResult) {
        val value = objectMapper.writeValueAsString(result)
        redis.opsForValue().set(FirstComeRedisKeys.result(templateId, userId), value, Duration.ofDays(1))
    }
}
