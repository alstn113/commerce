package commerce.system.support

import commerce.order.outbox.infra.coupon.CouponHttp
import commerce.order.outbox.infra.coupon.CouponUnavailableException
import commerce.order.outbox.infra.coupon.dto.CouponResponse
import java.util.concurrent.ConcurrentLinkedQueue

class FaultyCouponHttp(private val delegate: CouponHttp) : CouponHttp {
    enum class Mode { FAIL_BEFORE, LOSE_RESPONSE, CRASH, TOO_MANY_REQUESTS }

    private val rules = ConcurrentLinkedQueue<Pair<String, Mode>>()

    @Volatile var afterReserve: (() -> Unit)? = null

    @Volatile var beforeOnce: Pair<String, () -> Unit>? = null

    fun fail(
        pathPart: String,
        mode: Mode,
    ): Boolean {
        return rules.add(pathPart to mode)
    }

    fun reset() {
        rules.clear()
        afterReserve = null
        beforeOnce = null
    }

    override fun post(
        path: String,
        body: Map<String, Any?>,
    ): CouponResponse {
        val pendingBefore = beforeOnce
        if (pendingBefore != null && path.contains(pendingBefore.first)) {
            beforeOnce = null
            pendingBefore.second()
        }
        val rule = rules.firstOrNull { candidate -> path.contains(candidate.first) }
        if (rule != null) {
            rules.remove(rule)
        }
        if (rule?.second == Mode.FAIL_BEFORE) {
            throw CouponUnavailableException()
        }
        if (rule?.second == Mode.TOO_MANY_REQUESTS) {
            return CouponResponse(
                status = TOO_MANY_REQUESTS,
                body = mapOf("code" to "TOO_MANY_REQUESTS"),
            )
        }
        if (rule?.second == Mode.CRASH) {
            throw IllegalStateException("예상 밖 오류(직렬화·버그 등)")
        }
        val response = delegate.post(path, body)
        if (path.endsWith("/reserve")) {
            afterReserve?.invoke()
        }
        if (rule?.second == Mode.LOSE_RESPONSE) {
            throw CouponUnavailableException()
        }
        return response
    }

    override fun get(path: String): CouponResponse {
        return delegate.get(path)
    }

    companion object {
        const val TOO_MANY_REQUESTS = 429
    }
}
