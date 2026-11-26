package commerce.coupon.infra.redis

import commerce.coupon.application.WaitingRoomPort
import commerce.coupon.application.WaitingRoomPort.Position
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

/**
 * 대기열(로드맵 3단계). 키는 응모 판정과 같은 해시태그 {템플릿}: 한도·순번·입장권·줄이 한 슬롯에.
 * - 줄: Sorted Set(점수 = Redis가 매기는 도착 순번, ZADD NX라 다시 서도 그 자리). G마켓 Redcarpet과 같은 모양.
 *   서버 시계를 점수로 쓰면 같은 밀리초 도착이 사용자 ID 글자 순으로 섞이고 서버 간 시계 차이도 순서에 들어감.
 * - 입장권: 해시(사용자 → 만료 시각). 응모 Lua가 확인하고 쓰면 지움.
 * - 입장: 이벤트마다 1초에 한 번만(SET NX PX 1000), 앞에서부터 n명. 서버가 여러 대여도 속도가 곱해지지 않음.
 */
@Component
class RedisWaitingRoom(private val redis: StringRedisTemplate) : WaitingRoomPort {
    private fun keys(t: Long) = listOf("fc:{$t}:max", "fc:{$t}:count", "fc:{$t}:queue", "fc:{$t}:passes", "fc:{$t}:admit", "fc:{$t}:seq")

    // 공통: 대기열 이벤트인지·매진인지·이미 입장권이 있는지
    private val head = """
        local v = redis.call('GET', KEYS[1])
        if not v then return 'NONE' end
        local limit, wr = string.match(v, '^(%d+)|?(%d?)$')
        if wr ~= '1' then return 'NOQUEUE' end
        if tonumber(redis.call('GET', KEYS[2]) or '0') >= tonumber(limit) then return 'SOLDOUT' end
        local exp = redis.call('HGET', KEYS[4], ARGV[1])
        if exp and tonumber(exp) >= tonumber(ARGV[2]) then return 'ADMITTED' end
    """.trimIndent()

    private val joinScript = DefaultRedisScript(head + """

        if not redis.call('ZSCORE', KEYS[3], ARGV[1]) then redis.call('ZADD', KEYS[3], redis.call('INCR', KEYS[6]), ARGV[1]) end
        local at = redis.call('PEXPIRETIME', KEYS[1])
        if at > 0 then for _, k in ipairs({KEYS[3], KEYS[6]}) do if redis.call('PTTL', k) == -1 then redis.call('PEXPIREAT', k, at) end end end
        return 'W' .. redis.call('ZRANK', KEYS[3], ARGV[1])
    """.trimIndent(), String::class.java)

    private val positionScript = DefaultRedisScript(head + """

        local r = redis.call('ZRANK', KEYS[3], ARGV[1])
        if not r then return 'NONE' end
        return 'W' .. r
    """.trimIndent(), String::class.java)

    private val admitScript = DefaultRedisScript("""
        if not redis.call('SET', KEYS[5], '1', 'NX', 'PX', 1000) then return 0 end -- 이번 1초엔 이미 입장시킴
        local v = redis.call('GET', KEYS[1])
        if not v then return 0 end
        local limit = tonumber(string.match(v, '^(%d+)'))
        local left = limit - tonumber(redis.call('GET', KEYS[2]) or '0')
        if left <= 0 then return 0 end -- 매진: 입장 멈춤
        local popped = redis.call('ZPOPMIN', KEYS[3], math.min(tonumber(ARGV[1]), left)) -- 남은 수보다 많이 들이지 않음
        local c = 0
        for i = 1, #popped, 2 do redis.call('HSET', KEYS[4], popped[i], tonumber(ARGV[2]) + tonumber(ARGV[3])); c = c + 1 end
        local at = redis.call('PEXPIRETIME', KEYS[1])
        if c > 0 and at > 0 and redis.call('PTTL', KEYS[4]) == -1 then redis.call('PEXPIREAT', KEYS[4], at) end
        return c
    """.trimIndent(), Long::class.java)

    private fun parse(r: String?): Position = when {
        r == null || r == "NONE" -> Position.None
        r == "NOQUEUE" -> Position.NoQueue
        r == "SOLDOUT" -> Position.SoldOut
        r == "ADMITTED" -> Position.Admitted
        r.startsWith("W") -> Position.Waiting(r.substring(1).toLong())
        else -> Position.None
    }

    override fun join(templateId: Long, userId: Long, now: Instant) =
        parse(redis.execute(joinScript, keys(templateId), userId.toString(), now.toEpochMilli().toString()))

    override fun position(templateId: Long, userId: Long, now: Instant) =
        parse(redis.execute(positionScript, keys(templateId), userId.toString(), now.toEpochMilli().toString()))

    override fun admit(templateId: Long, n: Int, now: Instant, passFor: Duration): Int =
        (redis.execute(admitScript, keys(templateId), n.toString(), now.toEpochMilli().toString(), passFor.toMillis().toString()) ?: 0L).toInt()
}
