package commerce.coupon.firstcome.infra.redis

import commerce.coupon.firstcome.application.port.WaitingRoom
import commerce.coupon.firstcome.application.port.WaitingRoom.Position
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.DefaultRedisScript
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * 대기열(로드맵 3단계). 키는 응모 판정과 같은 해시태그 {템플릿}: 한도·순번·입장권·줄이 한 슬롯에.
 * - 줄: Sorted Set(점수 = Redis가 매기는 도착 순번, ZADD NX라 다시 서도 그 자리). G마켓 Redcarpet과 같은 모양.
 *   서버 시계를 점수로 쓰면 같은 밀리초 도착이 사용자 ID 글자 순으로 섞이고 서버 간 시계 차이도 순서에 들어감.
 * - 입장권: 해시(사용자 → 만료 시각). 응모 Lua가 확인하고 쓰면 지움.
 * - 입장: 이벤트마다 1초에 한 번만(SET NX PX 1000), 앞에서부터 n명. 서버가 여러 대여도 속도가 곱해지지 않음.
 */
@Component
class RedisWaitingRoom(private val redis: StringRedisTemplate) : WaitingRoom {
    private fun keys(t: Long) = listOf("fc:{$t}:max", "fc:{$t}:count", "fc:{$t}:queue", "fc:{$t}:passes", "fc:{$t}:admit", "fc:{$t}:seq", "fc:{$t}:entries")

    // 시각은 모두 Redis TIME(입장권 발급·조회·응모 검증이 한 시계). 앱 서버 시계가 서로 달라도 만료가 어긋나지 않음
    private val nowMs = "local t = redis.call('TIME'); local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)\n"

    // 응모 판정과 같은 "온전히 열림" 검사: 한도·순번이 있고, 순번이 0보다 크면 당첨 기록도 있음.
    // 한도 키가 없으면 열린 적 없음·끝남(NONE), 한도는 있는데 나머지가 비면 복구 대기(RECOVERING: 복구 배치가 DB 기준으로 다시 지음, 줄은 그대로)
    private val healthy = """
        local v = redis.call('GET', KEYS[1])
        if not v then return 'NONE' end
        local n = redis.call('GET', KEYS[2])
        if not n or (tonumber(n) > 0 and redis.call('EXISTS', KEYS[7]) == 0) then return 'RECOVERING' end
        local limit, wr = string.match(v, '^(%d+)|?(%d?)$')
    """.trimIndent() + "\n"

    // 공통: 대기열 이벤트인지·매진인지·이미 입장권이 있는지(있으면 남은 ms)
    private val head = nowMs + healthy + """
        if wr ~= '1' then return 'NOQUEUE' end
        if tonumber(n) >= tonumber(limit) then return 'SOLDOUT' end
        local exp = redis.call('HGET', KEYS[4], ARGV[1])
        if exp and now < tonumber(exp) then return 'A' .. (tonumber(exp) - now) end -- 유효 구간은 now < exp(응모 Lua와 같은 경계)
    """.trimIndent()

    private val joinScript = DefaultRedisScript(head + """

        if not redis.call('ZSCORE', KEYS[3], ARGV[1]) then
            if redis.call('EXISTS', KEYS[6]) == 0 then -- 순번 키만 잃었으면 줄 맨 뒤 점수부터 이어감(앞사람보다 앞 번호를 받지 않게)
                local last = redis.call('ZRANGE', KEYS[3], -1, -1, 'WITHSCORES')
                redis.call('SET', KEYS[6], last[2] or 0)
            end
            redis.call('ZADD', KEYS[3], redis.call('INCR', KEYS[6]), ARGV[1])
        end
        local at = redis.call('PEXPIRETIME', KEYS[1])
        if at > 0 then for _, k in ipairs({KEYS[3], KEYS[6]}) do if redis.call('PTTL', k) == -1 then redis.call('PEXPIREAT', k, at) end end end
        return 'W' .. redis.call('ZRANK', KEYS[3], ARGV[1])
    """.trimIndent(), String::class.java)

    private val positionScript = DefaultRedisScript(head + """

        local r = redis.call('ZRANK', KEYS[3], ARGV[1])
        if not r then return 'NONE' end
        return 'W' .. r
    """.trimIndent(), String::class.java)

    private val admitScript = DefaultRedisScript(nowMs + healthy.replace("return 'NONE'", "return 0").replace("return 'RECOVERING'", "return 0") + """
        if not redis.call('SET', KEYS[5], '1', 'NX', 'PX', 1000) then return 0 end -- 이번 1초엔 이미 입장시킴
        local left = tonumber(limit) - tonumber(n)
        if left <= 0 then return 0 end -- 매진: 입장 멈춤
        local popped = redis.call('ZPOPMIN', KEYS[3], math.min(tonumber(ARGV[1]), left)) -- 한 번에 남은 수보다 많이 들이지 않음
        local at = redis.call('PEXPIRETIME', KEYS[1])
        local exp = now + tonumber(ARGV[2])
        if at > 0 and at < exp then exp = at end -- 행사가 먼저 끝나면 입장권도 그때까지(조회가 남은 시간을 부풀리지 않게)
        local c = 0
        for i = 1, #popped, 2 do
            redis.call('HSET', KEYS[4], popped[i], exp)
            redis.call('HPEXPIREAT', KEYS[4], exp, 'FIELDS', 1, popped[i]) -- 안 쓴 입장권은 필드째 만료(Redis 7.4), 행사 끝까지 쌓이지 않음
            c = c + 1
        end
        if c > 0 and at > 0 and redis.call('PTTL', KEYS[4]) == -1 then redis.call('PEXPIREAT', KEYS[4], at) end
        return c
    """.trimIndent(), Long::class.java)

    private fun parse(r: String?): Position = when {
        r == null || r == "NONE" -> Position.None
        r == "NOQUEUE" -> Position.NoQueue
        r == "SOLDOUT" -> Position.SoldOut
        r == "RECOVERING" -> Position.Recovering
        r.startsWith("A") -> Position.Admitted(r.substring(1).toLong())
        r.startsWith("W") -> Position.Waiting(r.substring(1).toLong())
        else -> Position.None
    }

    override fun join(templateId: Long, userId: Long) = parse(redis.execute(joinScript, keys(templateId), userId.toString()))

    override fun position(templateId: Long, userId: Long) = parse(redis.execute(positionScript, keys(templateId), userId.toString()))

    override fun admit(templateId: Long, n: Int, passFor: Duration): Int =
        (redis.execute(admitScript, keys(templateId), n.toString(), passFor.toMillis().toString()) ?: 0L).toInt()
}
