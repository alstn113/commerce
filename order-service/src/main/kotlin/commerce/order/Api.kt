package commerce.order

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.ResponseEntity
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

data class ProductRequest(val name: String, val price: Long, val stock: Int)
data class QuantityRequest(val quantity: Int)
data class PrepareRequest(val userId: Long, val userCouponId: Long? = null)
/** 토스 결제창 successUrl로 받은 값. orderId(토스) = paymentAttemptId. */
data class ConfirmRequest(val userId: Long, val paymentKey: String, val paymentAttemptId: String, val amount: Long)
data class CancelRequest(val userId: Long, val fault: String = "CUSTOMER", val quantities: Map<Long, Int>? = null)

@RestController
class OrderController(
    private val orders: OrderService,
    private val payments: PaymentService,
    private val cancels: CancelService,
) {
    @PostMapping("/products")
    fun createProduct(@RequestBody r: ProductRequest) = mapOf("productId" to orders.createProduct(r.name, r.price, r.stock))

    @GetMapping("/users/{userId}/cart")
    fun cart(@PathVariable userId: Long) = orders.cart(userId)

    @PostMapping("/users/{userId}/cart/items/{productId}")
    fun add(@PathVariable userId: Long, @PathVariable productId: Long, @RequestBody r: QuantityRequest) =
        orders.addToCart(userId, productId, r.quantity)

    @PutMapping("/users/{userId}/cart/items/{productId}")
    fun set(@PathVariable userId: Long, @PathVariable productId: Long, @RequestBody r: QuantityRequest) =
        orders.setCartQuantity(userId, productId, r.quantity)

    @DeleteMapping("/users/{userId}/cart/items/{productId}")
    fun remove(@PathVariable userId: Long, @PathVariable productId: Long) = orders.removeFromCart(userId, productId)

    @PostMapping("/users/{userId}/orders")
    fun place(@PathVariable userId: Long) = mapOf("orderId" to orders.placeOrder(userId))

    @GetMapping("/orders/{orderId}")
    fun order(@PathVariable orderId: Long) = orders.order(orderId)

    @PostMapping("/orders/{orderId}/payments/prepare")
    fun prepare(@PathVariable orderId: Long, @RequestBody r: PrepareRequest) =
        payments.prepare(orderId, r.userId, r.userCouponId).let { ResponseEntity.status(it.status).body(it) }

    @PostMapping("/orders/{orderId}/payments/confirm")
    fun confirm(@PathVariable orderId: Long, @RequestBody r: ConfirmRequest) =
        payments.confirm(orderId, r.userId, r.paymentAttemptId, r.paymentKey, r.amount).let { ResponseEntity.status(it.status).body(it) }

    @PostMapping("/orders/{orderId}/payments/{attemptId}/abandon")
    fun abandon(@PathVariable orderId: Long, @PathVariable attemptId: String, @RequestBody r: PrepareRequest) =
        payments.abandon(orderId, r.userId, attemptId)

    @PostMapping("/orders/{orderId}/cancel")
    fun cancel(@PathVariable orderId: Long, @RequestBody r: CancelRequest) =
        mapOf("refund" to cancels.cancel(orderId, r.userId, r.quantities, r.fault))

    /** 토스 웹훅. 10초 안에 200을 줘야 재전송이 멈춥니다(최대 7회). 처리는 조회로 재확인하는 짧은 일만. */
    @PostMapping("/webhooks/toss")
    fun tossWebhook(@RequestBody body: Map<String, Any?>): ResponseEntity<Unit> {
        @Suppress("UNCHECKED_CAST")
        val orderId = (body["data"] as? Map<String, Any?>)?.get("orderId") as? String
        if (body["eventType"] == "PAYMENT_STATUS_CHANGED" && orderId != null) payments.onWebhook(orderId)
        return ResponseEntity.ok().build()
    }

    @ExceptionHandler(ApiException::class)
    fun handle(e: ApiException) = ResponseEntity.status(e.status).body(mapOf("code" to e.code))
}

@Component
@EnableScheduling
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class Jobs(
    private val relay: OutboxRelay,
    private val orders: OrderService,
    private val payments: PaymentService,
) {
    @Scheduled(fixedDelay = 1000) fun relay() { relay.relayOnce() }
    @Scheduled(fixedDelay = 10_000) fun expire() { orders.expireUnpaid() }
    @Scheduled(fixedDelay = 10_000) fun reconcile() { payments.reconcile() }
    @Scheduled(fixedDelay = 10_000) fun hold() { payments.cancelHeld() }
}
