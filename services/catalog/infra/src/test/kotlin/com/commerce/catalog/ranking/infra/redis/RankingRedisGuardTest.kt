package com.commerce.catalog.ranking.infra.redis

import com.commerce.catalog.ranking.infra.redis.config.RankingRedisProperties
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import org.springframework.data.redis.RedisConnectionFailureException
import org.springframework.data.redis.connection.RedisSentinelConfiguration
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.RedisCallback
import org.springframework.data.redis.core.StringRedisTemplate
import java.util.Properties

class RankingRedisGuardTest :
    DescribeSpec({
        fun guard(
            connectionFactory: LettuceConnectionFactory,
            memoryInfo: () -> Properties?,
            requireNoeviction: Boolean = true,
        ): RankingRedisGuard {
            val stringRedisTemplate = mockk<StringRedisTemplate>()
            every { stringRedisTemplate.execute(any<RedisCallback<Properties?>>()) } answers { memoryInfo() }
            return RankingRedisGuard(
                lettuceConnectionFactory = connectionFactory,
                stringRedisTemplate = stringRedisTemplate,
                rankingRedisProperties = RankingRedisProperties(requireNoeviction = requireNoeviction),
            )
        }

        fun noeviction(): Properties {
            return Properties().apply { setProperty("maxmemory_policy", "noeviction") }
        }

        describe("랭킹 Redis 기동 검사") {
            it("센티널 접속은 단일 노드가 아니라서 거절한다") {
                val connectionFactory = LettuceConnectionFactory(
                    RedisSentinelConfiguration("master", setOf("sentinel.internal:26379")),
                )
                val guard = guard(connectionFactory = connectionFactory, memoryInfo = ::noeviction)

                shouldThrow<IllegalStateException> { guard.afterPropertiesSet() }
                    .message
                    .shouldContain("단일 노드")
            }

            it("noeviction을 요구하는데 퇴출 정책 확인이 실패하면 기동을 거절한다") {
                val connectionFactory = LettuceConnectionFactory(RedisStandaloneConfiguration("ranking.internal", 6380))
                val guard = guard(
                    connectionFactory = connectionFactory,
                    memoryInfo = { throw RedisConnectionFailureException("NOPERM") },
                )

                shouldThrow<IllegalStateException> { guard.afterPropertiesSet() }
                    .message
                    .shouldContain("확인하지 못했습니다")
            }

            it("퇴출 정책 응답에 정책이 없으면 기동을 거절한다") {
                val connectionFactory = LettuceConnectionFactory(RedisStandaloneConfiguration("ranking.internal", 6380))
                val guard = guard(connectionFactory = connectionFactory, memoryInfo = { Properties() })

                shouldThrow<IllegalStateException> { guard.afterPropertiesSet() }
                    .message
                    .shouldContain("noeviction")
            }

            it("noeviction을 요구하지 않으면 정책을 확인하지 않고 통과한다") {
                val connectionFactory = LettuceConnectionFactory(RedisStandaloneConfiguration("ranking.internal", 6380))
                val guard = guard(
                    connectionFactory = connectionFactory,
                    memoryInfo = { throw RedisConnectionFailureException("NOPERM") },
                    requireNoeviction = false,
                )

                shouldNotThrowAny { guard.afterPropertiesSet() }
            }

            it("noeviction이면 통과한다") {
                val connectionFactory = LettuceConnectionFactory(RedisStandaloneConfiguration("ranking.internal", 6380))
                val guard = guard(connectionFactory = connectionFactory, memoryInfo = ::noeviction)

                shouldNotThrowAny { guard.afterPropertiesSet() }
                connectionFactory.database shouldBe 0
            }
        }
    })
