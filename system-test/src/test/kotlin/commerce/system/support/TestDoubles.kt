package commerce.system.support

import commerce.order.cancel.application.*
import commerce.order.cancel.application.dto.*
import commerce.order.cancel.application.exception.*
import commerce.order.cancel.application.port.*
import commerce.order.cancel.domain.*
import commerce.order.cart.application.*
import commerce.order.cart.application.dto.*
import commerce.order.cart.application.port.*
import commerce.order.common.application.exception.*
import commerce.order.common.application.port.*
import commerce.order.common.presentation.api.*
import commerce.order.order.application.*
import commerce.order.order.application.dto.*
import commerce.order.order.application.exception.*
import commerce.order.order.application.port.*
import commerce.order.order.domain.*
import commerce.order.order.presentation.api.*
import commerce.order.outbox.application.*
import commerce.order.outbox.application.dto.*
import commerce.order.outbox.application.port.*
import commerce.order.outbox.domain.*
import commerce.order.outbox.infra.coupon.*
import commerce.order.outbox.infra.coupon.dto.*
import commerce.order.outbox.infra.kafka.*
import commerce.order.payment.application.*
import commerce.order.payment.application.dto.*
import commerce.order.payment.application.exception.*
import commerce.order.payment.application.port.*
import commerce.order.payment.domain.*
import commerce.order.payment.infra.toss.*
import commerce.order.payment.infra.toss.dto.*
import commerce.order.payment.presentation.api.*
import commerce.order.product.application.*
import commerce.order.product.application.port.*
import commerce.order.reconciliation.application.*
import commerce.order.reconciliation.application.dto.*
import commerce.order.reconciliation.application.port.*
import commerce.order.reconciliation.domain.*
import java.util.concurrent.ConcurrentLinkedQueue

/** 쿠폰 서비스로 가는 호출에 장애를 끼웁니다. */
class FaultyCouponHttp(private val delegate: CouponHttp) : CouponHttp {
    enum class Mode { FAIL_BEFORE, LOSE_RESPONSE, CRASH }

    private val rules = ConcurrentLinkedQueue<Pair<String, Mode>>()
    @Volatile var afterReserve: (() -> Unit)? = null
    /** 다음 한 번의 호출 직전에 실행(경로 일부가 맞을 때) */
    @Volatile var beforeOnce: Pair<String, () -> Unit>? = null

    fun fail(pathPart: String, mode: Mode) = rules.add(pathPart to mode)
    fun reset() { rules.clear(); afterReserve = null; beforeOnce = null }

    override fun post(path: String, body: Map<String, Any?>): CouponResponse {
        beforeOnce?.takeIf { path.contains(it.first) }?.let { beforeOnce = null; it.second() }
        val rule = rules.firstOrNull { path.contains(it.first) }?.also { rules.remove(it) }
        if (rule?.second == Mode.FAIL_BEFORE) throw CouponUnavailableException()
        if (rule?.second == Mode.CRASH) throw IllegalStateException("예상 밖 오류(직렬화·버그 등)")
        val res = delegate.post(path, body)
        if (path.endsWith("/reserve")) afterReserve?.invoke()
        if (rule?.second == Mode.LOSE_RESPONSE) throw CouponUnavailableException()
        return res
    }

    override fun get(path: String) = delegate.get(path)
}

/** Kafka 발행에 장애를 끼웁니다. */
class FaultyEventPublisher(private val delegate: EventPublishPort) : EventPublishPort {
    val failNext = java.util.concurrent.atomic.AtomicInteger()
    override fun publish(key: String, value: String): java.util.concurrent.CompletableFuture<*> {
        if (failNext.getAndUpdate { maxOf(0, it - 1) } > 0) return java.util.concurrent.CompletableFuture.failedFuture<Unit>(IllegalStateException("broker unavailable"))
        return delegate.publish(key, value)
    }
}
