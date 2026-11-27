package com.daon.commerce.catalog.ranking.infra.redis

import com.daon.commerce.catalog.ranking.infra.redis.config.RankingRedisProperties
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
            couponHost: String = "localhost",
            couponPort: Int = 6379,
        ): RankingRedisGuard {
            val stringRedisTemplate = mockk<StringRedisTemplate>()
            every { stringRedisTemplate.execute(any<RedisCallback<Properties?>>()) } answers { memoryInfo() }
            return RankingRedisGuard(
                lettuceConnectionFactory = connectionFactory,
                stringRedisTemplate = stringRedisTemplate,
                rankingRedisProperties = RankingRedisProperties(
                    couponHost = couponHost,
                    couponPort = couponPort,
                    requireNoeviction = requireNoeviction,
                ),
            )
        }

        fun noeviction(): Properties {
            return Properties().apply { setProperty("maxmemory_policy", "noeviction") }
        }

        describe("랭킹 Redis 기동 검사") {
            it("실제 연결 설정의 호스트와 포트가 쿠폰 Redis와 같으면 호스트 이름의 대소문자가 달라도 거절한다") {
                val connectionFactory = LettuceConnectionFactory(RedisStandaloneConfiguration("redis.internal", 6390))
                val guard = guard(
                    connectionFactory = connectionFactory,
                    memoryInfo = ::noeviction,
                    couponHost = "REDIS.internal",
                    couponPort = 6390,
                )

                shouldThrow<IllegalStateException> { guard.afterPropertiesSet() }
                    .message
                    .shouldContain("같은 인스턴스")
            }

            it("URL로 지정한 접속 대상도 실제 연결 설정으로 비교해 쿠폰 Redis와 같으면 거절한다") {
                val configuration = LettuceConnectionFactory.createRedisConfiguration("redis://127.0.0.1:6390/2")
                val guard = guard(
                    connectionFactory = LettuceConnectionFactory(configuration),
                    memoryInfo = ::noeviction,
                    couponHost = "localhost",
                    couponPort = 6390,
                )

                shouldThrow<IllegalStateException> { guard.afterPropertiesSet() }
                    .message
                    .shouldContain("127.0.0.1:6390/2")
            }

            it("센티널 접속은 호스트를 비교할 수 없어 거절한다") {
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

            it("noeviction을 요구하지 않으면 정책을 확인하지 않고 다른 인스턴스는 통과한다") {
                val connectionFactory = LettuceConnectionFactory(RedisStandaloneConfiguration("ranking.internal", 6380))
                val guard = guard(
                    connectionFactory = connectionFactory,
                    memoryInfo = { throw RedisConnectionFailureException("NOPERM") },
                    requireNoeviction = false,
                )

                shouldNotThrowAny { guard.afterPropertiesSet() }
            }

            it("다른 인스턴스이고 noeviction이면 통과한다") {
                val connectionFactory = LettuceConnectionFactory(RedisStandaloneConfiguration("ranking.internal", 6380))
                val guard = guard(connectionFactory = connectionFactory, memoryInfo = ::noeviction)

                shouldNotThrowAny { guard.afterPropertiesSet() }
                connectionFactory.database shouldBe 0
            }
        }
    })
