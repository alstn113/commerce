package com.commerce.order

import com.commerce.order.outbox.infra.coupon.CouponClient
import com.commerce.order.outbox.infra.coupon.CouponUnavailableException
import com.commerce.order.outbox.infra.coupon.dto.CouponDiscountsResponse
import com.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import org.springframework.http.ResponseEntity
import java.util.concurrent.ConcurrentLinkedQueue

class FaultyCouponClient(private val delegate: CouponClient) : CouponClient {
    enum class Mode { FAIL_BEFORE, LOSE_RESPONSE }

    private val rules = ConcurrentLinkedQueue<Pair<String, Mode>>()

    @Volatile var afterReserve: (() -> Unit)? = null

    fun fail(pathPart: String, mode: Mode): Boolean {
        return rules.add(pathPart to mode)
    }

    fun reset() {
        rules.clear()
        afterReserve = null
    }

    override fun post(path: String, body: Any): ResponseEntity<CouponUsageResponse> {
        val rule = rules.firstOrNull { candidate -> path.contains(candidate.first) }
        if (rule != null) {
            rules.remove(rule)
        }
        if (rule?.second == Mode.FAIL_BEFORE) {
            throw CouponUnavailableException()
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

    override fun getDiscounts(path: String): ResponseEntity<CouponDiscountsResponse> {
        val rule = rules.firstOrNull { candidate -> path.contains(candidate.first) }
        if (rule != null) {
            rules.remove(rule)
        }
        if (rule?.second == Mode.FAIL_BEFORE || rule?.second == Mode.LOSE_RESPONSE) {
            throw CouponUnavailableException()
        }
        return delegate.getDiscounts(path)
    }
}
