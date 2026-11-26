package commerce.order.infra

import commerce.order.infra.redis.RedisStockGate
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.data.redis.connection.RedisStandaloneConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.StringRedisTemplate
import java.time.Duration

class RedisStockGateTest : DescribeSpec({
    describe("Redis가 죽었을 때") {
        it("거르지 않고 통과시켜 DB가 판정하게 한다") {
            // 아무것도 듣지 않는 포트: 연결이 실패해도 주문은 막히지 않아야 합니다(게이트는 원본이 아님)
            val factory = LettuceConnectionFactory(RedisStandaloneConfiguration("127.0.0.1", 1),
                LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(200)).build()).apply { afterPropertiesSet() }
            val gate = RedisStockGate(StringRedisTemplate(factory))
            gate.take(1, 1) shouldBe true
            gate.giveBack(1, 1) // 예외를 던지지 않음
            gate.sync(mapOf(1L to 3))
            factory.destroy()
        }
    }
})
