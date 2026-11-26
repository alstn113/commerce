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
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

data class ProductRequest(val name: String, val price: Long, val stock: Int)
data class QuantityRequest(val quantity: Int)
data class PrepareRequest(val userCouponId: Long? = null)
/** 결제창 successUrl로 받은 값. orderId(토스) = paymentAttemptId. */
data class ConfirmRequest(val paymentKey: String, val paymentAttemptId: String, val amount: Long)
/** 귀책은 받지 않습니다: 고객이 SELLER를 고르면 만료 쿠폰 대신 보상 쿠폰이 나갑니다. 판매자 귀책 취소는 운영 API 자리. */
data class CancelRequest(val quantities: Map<Long, Int>? = null)

/** 사용자 ID는 게이트웨이가 인증한 뒤 넣는 헤더에서만 받습니다(경로·본문의 사용자 ID는 클라이언트가 바꿀 수 있음). */
const val USER_HEADER = "X-User-Id"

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

    @GetMapping("/cart")
    fun cart(@RequestHeader(USER_HEADER) userId: Long) = getCart(userId)

    @PostMapping("/cart/items/{productId}")
    fun add(@RequestHeader(USER_HEADER) userId: Long, @PathVariable productId: Long, @RequestBody r: QuantityRequest) = addCartItem(userId, productId, r.quantity)

    @PutMapping("/cart/items/{productId}")
    fun set(@RequestHeader(USER_HEADER) userId: Long, @PathVariable productId: Long, @RequestBody r: QuantityRequest) = changeCartItemQuantity(userId, productId, r.quantity)

    @DeleteMapping("/cart/items/{productId}")
    fun remove(@RequestHeader(USER_HEADER) userId: Long, @PathVariable productId: Long) = removeCartItem(userId, productId)

    @PostMapping("/orders")
    fun place(@RequestHeader(USER_HEADER) userId: Long) = mapOf("orderId" to placeOrder(userId))

    @GetMapping("/orders/{orderId}")
    fun order(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long) = getOrder(orderId, userId)

    @PostMapping("/orders/{orderId}/payments/prepare")
    fun prepare(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @RequestBody r: PrepareRequest) =
        preparePayment(orderId, userId, r.userCouponId).let { ResponseEntity.status(it.status).body(it) }

    @PostMapping("/orders/{orderId}/payments/confirm")
    fun confirm(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @RequestBody r: ConfirmRequest) =
        confirmPayment(orderId, userId, r.paymentAttemptId, r.paymentKey, r.amount).let { ResponseEntity.status(it.status).body(it) }

    @PostMapping("/orders/{orderId}/payments/{attemptId}/abandon")
    fun abandon(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @PathVariable attemptId: String) = abandonPayment(orderId, userId, attemptId)

    @PostMapping("/orders/{orderId}/cancel")
    fun cancel(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @RequestBody r: CancelRequest) =
        mapOf("refund" to cancelOrder(orderId, userId, r.quantities, CancelFault.CUSTOMER))

    @ExceptionHandler(ApiException::class)
    fun handle(e: ApiException) = ResponseEntity.status(e.status).body(mapOf("code" to e.code))
}
