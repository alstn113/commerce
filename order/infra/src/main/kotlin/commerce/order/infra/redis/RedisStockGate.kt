package commerce.order.infra.redis

import commerce.order.application.StockGatePort
import org.slf4j.LoggerFactory
import org.springframework.data.redis.core.StringRedisTemplate

/**
 * Redis 재고 게이트. `DECRBY` 하나로 원자적으로 깎고 모자라면 되돌립니다(Lua는 쓰지 않음: 올리브영은 Lua로 처리량 −21%).
 * 값이 없으면(동기화 전) 거르지 않고 통과, Redis 장애도 통과: 이 게이트는 원본이 아닙니다.
 */
class RedisStockGate(private val redis: StringRedisTemplate) : StockGatePort {
    private val log = LoggerFactory.getLogger(javaClass)
    private fun key(productId: Long) = "stock:$productId"

    override fun take(productId: Long, quantity: Int): Boolean = try {
        // 없는 키에 DECRBY하면 음수 키가 생겨 계속 거절하므로, 값이 있을 때만 깎습니다(왕복 2번, 키가 생긴 뒤에는 첫 번째만 의미).
        if (redis.hasKey(key(productId)) != true) true
        else {
            val left = redis.opsForValue().decrement(key(productId), quantity.toLong()) ?: 0
            if (left >= 0) true else { redis.opsForValue().increment(key(productId), quantity.toLong()); false }
        }
    } catch (e: Exception) {
        log.warn("stock gate unavailable, letting DB decide: {}", e.message)
        true
    }

    override fun giveBack(productId: Long, quantity: Int) {
        runCatching { if (redis.hasKey(key(productId)) == true) redis.opsForValue().increment(key(productId), quantity.toLong()) }
            .onFailure { log.warn("stock gate give-back failed (sync will fix): {}", it.message) }
    }

    override fun sync(stocks: Map<Long, Int>) {
        runCatching {
            redis.executePipelined { c -> stocks.forEach { (id, s) -> c.stringCommands().set(key(id).toByteArray(), s.toString().toByteArray()) }; null }
        }.onFailure { log.warn("stock gate sync failed: {}", it.message) }
    }
}

/** 게이트를 끈 환경(설정 `commerce.stock-gate` 없음): 모두 통과, DB가 판정. */
class NoStockGate : StockGatePort {
    override val enabled = false
    override fun take(productId: Long, quantity: Int) = true
    override fun giveBack(productId: Long, quantity: Int) {}
    override fun sync(stocks: Map<Long, Int>) {}
}
