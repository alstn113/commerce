package com.commerce.notification.infra.sender

import com.commerce.support.Containers
import com.commerce.support.concurrently
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.StringRedisTemplate

class RedisNotificationSendLimiterIT {
    private val first = connection()
    private val second = connection()

    @AfterEach
    fun close() {
        first.destroy()
        second.destroy()
    }

    @Test
    fun `서로 다른 워커가 한도를 나눠 쓰고 1초가 지나면 다시 허용한다`() {
        val firstRedis = StringRedisTemplate(first)
        val secondRedis = StringRedisTemplate(second)
        firstRedis.delete("notification:provider:send-window")
        secondRedis.hasKey("notification:provider:send-window") shouldBe false

        val firstWorker = RedisNotificationSendLimiter(firstRedis, limitPerSecond = 2)
        val secondWorker = RedisNotificationSendLimiter(secondRedis, limitPerSecond = 2)
        firstWorker.reserveOrRetryAfter() shouldBe null
        secondWorker.reserveOrRetryAfter() shouldBe null
        (checkNotNull(firstWorker.reserveOrRetryAfter()).toMillis() in 1L..1000L) shouldBe true
        (checkNotNull(secondWorker.reserveOrRetryAfter()).toMillis() in 1L..1000L) shouldBe true
        eventually { secondWorker.reserveOrRetryAfter() shouldBe null }
    }

    @Test
    fun `두 연결이 동시에 스무 번 요청해도 합산 두 건만 통과한다`() {
        val firstRedis = StringRedisTemplate(first)
        val secondRedis = StringRedisTemplate(second)
        val key = "notification:provider:send-window"
        firstRedis.delete(key)
        secondRedis.hasKey(key) shouldBe false
        val workers = listOf(RedisNotificationSendLimiter(firstRedis, 2), RedisNotificationSendLimiter(secondRedis, 2))

        val startedAt = System.nanoTime()
        val accepted = concurrently(20) { request -> workers[request % workers.size].reserveOrRetryAfter() == null }
        (System.nanoTime() - startedAt < 1_000_000_000L) shouldBe true
        accepted.count { it } shouldBe 2
    }

    private fun connection(): LettuceConnectionFactory {
        val redis = Containers.valkey
        val configuration = RedisStandaloneConfiguration(redis.host, redis.getMappedPort(Containers.VALKEY_PORT))
        return LettuceConnectionFactory(configuration).apply { afterPropertiesSet() }
    }
}
