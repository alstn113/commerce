package commerce.coupon.firstcome.infra.redis

import commerce.coupon.common.application.port.FirstComeGate
import commerce.coupon.common.application.port.FirstComeGate.Entry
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
class RedisFirstComeGate(private val redis: StringRedisTemplate) : FirstComeGate {
    // 해시태그 {템플릿}: Redis Cluster로 옮겨도 Lua가 쓰는 세 키가 같은 슬롯에 있어야 함(아니면 CROSSSLOT 오류)
    private fun max(t: Long) = "fc:{$t}:max"
    private fun entries(t: Long) = "fc:{$t}:entries"
    private fun count(t: Long) = "fc:{$t}:count"
    private fun passes(t: Long) = "fc:{$t}:passes"

    private val enterScript = DefaultRedisScript(
        """
        local v = redis.call('GET', KEYS[1])
        if not v then return 'NONE' end
        local limit, wr = string.match(v, '^(%d+)|?(%d?)$') -- 한도와 대기열 여부를 한 키에(따로 두면 그 키만 잃었을 때 대기열 없이 열림)
        local n = redis.call('GET', KEYS[3])
        if not n then return 'NONE' end -- 순번 키만 잃었으면 0부터 세지 않고 닫음(복구 배치가 DB 기준으로 다시 지음)
        if tonumber(n) > 0 and redis.call('EXISTS', KEYS[2]) == 0 then return 'NONE' end -- 당첨 기록만 잃어도 닫음(이미 받은 사람이 또 받거나 남은 자리를 매진으로 오판)
        if redis.call('HEXISTS', KEYS[2], ARGV[1]) == 1 then return 'ALREADY' end
        if wr == '1' then -- 대기열 이벤트: 유효한 입장권이 있어야 응모
            local exp = redis.call('HGET', KEYS[4], ARGV[1])
            local t = redis.call('TIME') -- 입장권 만료는 Redis 시계로(발급도 Redis 시계)
            if not exp or tonumber(exp) <= tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000) then return 'NOT_ADMITTED' end -- 유효 구간 now < exp
        end
        if tonumber(n) >= tonumber(limit) then return 'SOLD_OUT' end
        redis.call('INCR', KEYS[3])
        redis.call('HSET', KEYS[2], ARGV[1], ARGV[2])
        if wr == '1' then redis.call('HDEL', KEYS[4], ARGV[1]) end -- 입장권은 한 번 쓰면 끝
        local at = redis.call('PEXPIRETIME', KEYS[1])
        if at > 0 and redis.call('PTTL', KEYS[2]) == -1 then redis.call('PEXPIREAT', KEYS[2], at) end -- 처음 생긴 해시도 이벤트와 함께 만료
        return 'WON'
        """.trimIndent(), String::class.java,
    )

    /** 열기를 한 번에: 이미 열려 있으면 그대로, 아니면 당첨 기록·순번을 DB 기준으로 채우고 정확한 종료 시각에 만료(PEXPIREAT). */
    private val openScript = DefaultRedisScript(
        """
        local c = redis.call('GET', KEYS[3])
        if redis.call('EXISTS', KEYS[1]) == 1 and c and (tonumber(c) == 0 or redis.call('EXISTS', KEYS[2]) == 1) then return 0 end -- 온전하면 이미 열림
        redis.call('DEL', KEYS[2], KEYS[3])
        local n = 0
        for i = 3, #ARGV do redis.call('HSET', KEYS[2], ARGV[i], '0'); n = n + 1 end
        redis.call('SET', KEYS[3], n)
        redis.call('SET', KEYS[1], ARGV[1])
        for i = 1, 3 do redis.call('PEXPIREAT', KEYS[i], ARGV[2]) end
        return 1
        """.trimIndent(), Long::class.java,
    )

    override fun open(templateId: Long, maxIssueCount: Int, until: Instant, taken: List<Long>, waitingRoom: Boolean) {
        if (!until.isAfter(Instant.now())) return // 끝난 이벤트는 열지 않음
        redis.execute(openScript, listOf(max(templateId), entries(templateId), count(templateId)),
            if (waitingRoom) "$maxIssueCount|1" else maxIssueCount.toString(), until.toEpochMilli().toString(), *taken.map { it.toString() }.toTypedArray())
    }

    /** 온전히 열림 = 한도·순번이 있고, 순번이 0보다 크면 당첨 기록도 있음. 아니면 복구 배치가 DB 기준으로 다시 지음 */
    override fun isOpen(templateId: Long): Boolean {
        if (redis.hasKey(max(templateId)) != true) return false // 한도 키에 대기열 여부도 들어 있어 함께 사라지고 함께 복구됨
        val n = redis.opsForValue().get(count(templateId))?.toLong() ?: return false
        return n == 0L || redis.hasKey(entries(templateId)) == true
    }

    override fun enter(templateId: Long, userId: Long, now: Instant): Entry =
        when (redis.execute(enterScript, listOf(max(templateId), entries(templateId), count(templateId), passes(templateId)), userId.toString(), now.toEpochMilli().toString())) {
            "WON" -> Entry.WON
            "NOT_ADMITTED" -> Entry.NOT_ADMITTED
            "ALREADY" -> Entry.ALREADY
            "SOLD_OUT" -> Entry.SOLD_OUT
            else -> Entry.NOT_FIRST_COME
        }
}
