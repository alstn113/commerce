package commerce.coupon.infra.redis

import commerce.coupon.application.FirstComeGatePort
import commerce.coupon.application.FirstComeGatePort.Entry
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

/**
 * 선착순 응모 판정. "이미 응모? → 한도 남음? → 당첨 기록(사용자 → 응모 시각) + 순번 +1 + 만료"를 Lua 하나로 원자적으로 합니다.
 * 처음엔 SADD·INCR를 따로 썼다가(올리브영: Lua는 처리량 −21%) 리뷰에서 두 연산 사이 장애로 사람이 갇히고,
 * 매진 요청이 순번을 올려 되돌림과 엇갈리면 발급이 0장이 될 수 있음을 확인해 정확성을 택했습니다.
 * 매진 요청은 아무것도 쓰지 않으므로 순번은 한도를 넘지 않습니다. 카운터는 마스터에서(배민 2016: 레플리카 읽기로 과발급).
 */
@Component
class RedisFirstComeGate(private val redis: StringRedisTemplate) : FirstComeGatePort {
    // 해시태그 {템플릿}: Redis Cluster로 옮겨도 Lua가 쓰는 세 키가 같은 슬롯에 있어야 함(아니면 CROSSSLOT 오류)
    private fun max(t: Long) = "fc:{$t}:max"
    private fun entries(t: Long) = "fc:{$t}:entries"
    private fun count(t: Long) = "fc:{$t}:count"
    private val open = "fc:open"

    private val enterScript = DefaultRedisScript(
        """
        local limit = redis.call('GET', KEYS[1])
        if not limit then return 'NONE' end
        if redis.call('HEXISTS', KEYS[2], ARGV[1]) == 1 then return 'ALREADY' end
        local n = tonumber(redis.call('GET', KEYS[3]) or '0')
        if n >= tonumber(limit) then return 'SOLD_OUT' end
        redis.call('INCR', KEYS[3])
        redis.call('HSET', KEYS[2], ARGV[1], ARGV[2])
        local ttl = redis.call('PTTL', KEYS[1])
        if ttl > 0 then redis.call('PEXPIRE', KEYS[2], ttl); redis.call('PEXPIRE', KEYS[3], ttl) end
        return 'WON'
        """.trimIndent(), String::class.java,
    )

    override fun open(templateId: Long, maxIssueCount: Int, until: Instant) {
        val ttl = Duration.between(Instant.now(), until).coerceAtLeast(Duration.ofHours(1))
        redis.opsForValue().set(max(templateId), maxIssueCount.toString(), ttl)
        redis.opsForSet().add(open, templateId.toString())
    }

    override fun enter(templateId: Long, userId: Long, now: Instant): Entry =
        when (redis.execute(enterScript, listOf(max(templateId), entries(templateId), count(templateId)), userId.toString(), now.toEpochMilli().toString())) {
            "WON" -> Entry.WON
            "ALREADY" -> Entry.ALREADY
            "SOLD_OUT" -> Entry.SOLD_OUT
            else -> Entry.NOT_FIRST_COME
        }

    override fun hasEntered(templateId: Long, userId: Long) = redis.opsForHash<String, String>().hasKey(entries(templateId), userId.toString())

    override fun openTemplates(): List<Long> {
        val ids = redis.opsForSet().members(open).orEmpty().map { it.toLong() }
        val (alive, gone) = ids.partition { redis.hasKey(max(it)) == true }
        if (gone.isNotEmpty()) redis.opsForSet().remove(open, *gone.map { it.toString() }.toTypedArray()) // 끝난 이벤트 정리
        return alive
    }

    override fun entriesBefore(templateId: Long, before: Instant): Map<Long, Instant> =
        redis.opsForHash<String, String>().entries(entries(templateId))
            .map { (u, at) -> u.toLong() to Instant.ofEpochMilli(at.toLong()) }.filter { it.second.isBefore(before) }.toMap()
}
