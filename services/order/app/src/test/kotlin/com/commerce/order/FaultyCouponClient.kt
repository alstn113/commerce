package com.commerce.order

import com.commerce.order.outbox.infra.coupon.CouponClient
import com.commerce.order.outbox.infra.coupon.CouponUnavailableException
import com.commerce.order.outbox.infra.coupon.dto.CouponDiscountsResponse
import com.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import com.commerce.order.outbox.infra.coupon.dto.ReserveCouponRequest
import org.springframework.http.ResponseEntity
import java.util.concurrent.ConcurrentLinkedQueue

class FaultyCouponClient(private val delegate: CouponClient) : CouponClient {
    enum class Mode { FAIL_BEFORE, LOSE_RESPONSE }

    enum class Operation { RESERVE, DISCOUNTS }

    private val rules = ConcurrentLinkedQueue<Pair<Operation, Mode>>()

    @Volatile var afterReserve: (() -> Unit)? = null

    fun fail(operation: Operation, mode: Mode): Boolean {
        return rules.add(operation to mode)
    }

    fun reset() {
        rules.clear()
        afterReserve = null
    }

    override fun reserve(userCouponId: Long, request: ReserveCouponRequest): ResponseEntity<CouponUsageResponse> {
        val mode = takeFailure(Operation.RESERVE)
        if (mode == Mode.FAIL_BEFORE) {
            throw CouponUnavailableException()
        }
        val response = delegate.reserve(userCouponId = userCouponId, request = request)
        afterReserve?.invoke()
        if (mode == Mode.LOSE_RESPONSE) {
            throw CouponUnavailableException()
        }
        return response
    }

    override fun getDiscounts(userId: Long, orderAmount: Long): ResponseEntity<CouponDiscountsResponse> {
        if (takeFailure(Operation.DISCOUNTS) != null) {
            throw CouponUnavailableException()
        }
        return delegate.getDiscounts(userId = userId, orderAmount = orderAmount)
    }

    private fun takeFailure(operation: Operation): Mode? {
        return rules.firstOrNull { candidate -> candidate.first == operation && rules.remove(candidate) }?.second
    }
}
