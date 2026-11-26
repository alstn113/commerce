package commerce.coupon.infra.redis

import commerce.coupon.application.FirstComeGatePort
import commerce.coupon.application.FirstComeGatePort.Entry
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

/**
 * 선착순 응모 판정. `SADD`(1인 1장)와 `INCR`(순번) 둘 다 원자 연산이라, 순번이 한도 이하인 요청만 당첨되고 당첨자는 정확히 한도만큼입니다.
 * Lua로 묶지 않습니다(올리브영: Lua로 처리량 −21%, 이 두 연산은 따로여도 정확). 카운터는 마스터에서 읽고 씁니다(배민 2016: 레플리카 읽기로 과발급).
 */
@Component
class RedisFirstComeGate(private val redis: StringRedisTemplate) : FirstComeGatePort {
    private fun max(t: Long) = "fc:$t:max"
    private fun users(t: Long) = "fc:$t:users"
    private fun count(t: Long) = "fc:$t:count"

    override fun open(templateId: Long, maxIssueCount: Int, until: Instant) {
        val ttl = Duration.between(Instant.now(), until).coerceAtLeast(Duration.ofHours(1))
        redis.opsForValue().set(max(templateId), maxIssueCount.toString(), ttl)
    }

    override fun enter(templateId: Long, userId: Long): Entry {
        val limit = redis.opsForValue().get(max(templateId))?.toLong() ?: return Entry.NOT_FIRST_COME
        if (redis.opsForSet().add(users(templateId), userId.toString()) == 0L) return Entry.ALREADY
        val n = redis.opsForValue().increment(count(templateId)) ?: Long.MAX_VALUE
        if (n > limit) {
            redis.opsForSet().remove(users(templateId), userId.toString()) // 매진: 응모 기록에서 빼 "처리 중"으로 보이지 않게
            return Entry.SOLD_OUT
        }
        val ttl = redis.getExpire(max(templateId))
        if (ttl != null && ttl > 0 && n == 1L) { // 처음 한 번만: 응모 키도 한도 키와 함께 사라지게
            redis.expire(users(templateId), Duration.ofSeconds(ttl)); redis.expire(count(templateId), Duration.ofSeconds(ttl))
        }
        return Entry.WON
    }

    override fun undo(templateId: Long, userId: Long) {
        redis.opsForValue().decrement(count(templateId))
        redis.opsForSet().remove(users(templateId), userId.toString())
    }

    override fun hasEntered(templateId: Long, userId: Long) = redis.opsForSet().isMember(users(templateId), userId.toString()) == true
}
