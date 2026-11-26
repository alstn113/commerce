package commerce.order.presentation

import commerce.order.application.AbandonPaymentService
import commerce.order.application.AddCartItemService
import commerce.order.application.ApiException
import commerce.order.application.CancelOrderService
import commerce.order.application.ChangeCartItemQuantityService
import commerce.order.application.ConfirmPaymentService
import commerce.order.application.CreateProductService
import commerce.order.application.GetCartService
import commerce.order.application.GetOrderService
import commerce.order.application.HandlePaymentWebhookService
import commerce.order.application.PlaceOrderService
import commerce.order.application.PreparePaymentService
import commerce.order.application.RemoveCartItemService
import commerce.order.domain.CancelFault
import org.springframework.http.ResponseEntity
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
/** 결제창 successUrl로 받은 값. orderId(토스) = paymentAttemptId. */
data class ConfirmRequest(val userId: Long, val paymentKey: String, val paymentAttemptId: String, val amount: Long)
data class CancelRequest(val userId: Long, val fault: CancelFault = CancelFault.CUSTOMER, val quantities: Map<Long, Int>? = null)

@RestController
class OrderController(
    private val createProduct: CreateProductService,
    private val getCart: GetCartService,
    private val addCartItem: AddCartItemService,
    private val changeCartItemQuantity: ChangeCartItemQuantityService,
    private val removeCartItem: RemoveCartItemService,
    private val placeOrder: PlaceOrderService,
    private val getOrder: GetOrderService,
    private val preparePayment: PreparePaymentService,
    private val confirmPayment: ConfirmPaymentService,
    private val abandonPayment: AbandonPaymentService,
    private val cancelOrder: CancelOrderService,
) {
    @PostMapping("/products")
    fun createProduct(@RequestBody r: ProductRequest) = mapOf("productId" to createProduct(r.name, r.price, r.stock))

    @GetMapping("/users/{userId}/cart")
    fun cart(@PathVariable userId: Long) = getCart(userId)

    @PostMapping("/users/{userId}/cart/items/{productId}")
    fun add(@PathVariable userId: Long, @PathVariable productId: Long, @RequestBody r: QuantityRequest) = addCartItem(userId, productId, r.quantity)

    @PutMapping("/users/{userId}/cart/items/{productId}")
    fun set(@PathVariable userId: Long, @PathVariable productId: Long, @RequestBody r: QuantityRequest) = changeCartItemQuantity(userId, productId, r.quantity)

    @DeleteMapping("/users/{userId}/cart/items/{productId}")
    fun remove(@PathVariable userId: Long, @PathVariable productId: Long) = removeCartItem(userId, productId)

    @PostMapping("/users/{userId}/orders")
    fun place(@PathVariable userId: Long) = mapOf("orderId" to placeOrder(userId))

    @GetMapping("/orders/{orderId}")
    fun order(@PathVariable orderId: Long) = getOrder(orderId)

    @PostMapping("/orders/{orderId}/payments/prepare")
    fun prepare(@PathVariable orderId: Long, @RequestBody r: PrepareRequest) =
        preparePayment(orderId, r.userId, r.userCouponId).let { ResponseEntity.status(it.status).body(it) }

    @PostMapping("/orders/{orderId}/payments/confirm")
    fun confirm(@PathVariable orderId: Long, @RequestBody r: ConfirmRequest) =
        confirmPayment(orderId, r.userId, r.paymentAttemptId, r.paymentKey, r.amount).let { ResponseEntity.status(it.status).body(it) }

    @PostMapping("/orders/{orderId}/payments/{attemptId}/abandon")
    fun abandon(@PathVariable orderId: Long, @PathVariable attemptId: String, @RequestBody r: PrepareRequest) = abandonPayment(orderId, r.userId, attemptId)

    @PostMapping("/orders/{orderId}/cancel")
    fun cancel(@PathVariable orderId: Long, @RequestBody r: CancelRequest) = mapOf("refund" to cancelOrder(orderId, r.userId, r.quantities, r.fault))

    @ExceptionHandler(ApiException::class)
    fun handle(e: ApiException) = ResponseEntity.status(e.status).body(mapOf("code" to e.code))
}

/** 토스 웹훅. 10초 안에 200을 줘야 재전송이 멈춥니다(최대 7회). 처리는 조회로 재확인하는 짧은 일만. */
@RestController
class TossWebhookController(private val handleWebhook: HandlePaymentWebhookService) {
    @PostMapping("/webhooks/toss")
    fun tossWebhook(@RequestBody body: Map<String, Any?>): ResponseEntity<kotlin.Unit> {
        @Suppress("UNCHECKED_CAST")
        val orderId = (body["data"] as? Map<String, Any?>)?.get("orderId") as? String
        if (body["eventType"] == "PAYMENT_STATUS_CHANGED" && orderId != null) handleWebhook(orderId)
        return ResponseEntity.ok().build()
    }
}
