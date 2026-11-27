package commerce.order.presentation.api

import commerce.order.application.AbandonPaymentService
import commerce.order.application.AddCartItemService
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
import commerce.order.presentation.api.dto.AddCartItemRequest
import commerce.order.presentation.api.dto.CancelOrderRequest
import commerce.order.presentation.api.dto.ChangeCartItemQuantityRequest
import commerce.order.presentation.api.dto.ConfirmPaymentRequest
import commerce.order.presentation.api.dto.CreateProductRequest
import commerce.order.presentation.api.dto.CreatedProductResponse
import commerce.order.presentation.api.dto.OrderResponse
import commerce.order.presentation.api.dto.PaymentResponse
import commerce.order.presentation.api.dto.PlacedOrderResponse
import commerce.order.presentation.api.dto.PreparePaymentRequest
import commerce.order.presentation.api.dto.RefundResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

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
    fun createProduct(@RequestBody r: CreateProductRequest) = CreatedProductResponse(createProduct(r.name, r.price, r.stock))

    @GetMapping("/cart")
    fun cart(@RequestHeader(USER_HEADER) userId: Long) = getCart(userId)

    @PostMapping("/cart/items/{productId}")
    fun add(@RequestHeader(USER_HEADER) userId: Long, @PathVariable productId: Long, @RequestBody r: AddCartItemRequest) = addCartItem(userId, productId, r.quantity)

    @PutMapping("/cart/items/{productId}")
    fun set(@RequestHeader(USER_HEADER) userId: Long, @PathVariable productId: Long, @RequestBody r: ChangeCartItemQuantityRequest) = changeCartItemQuantity(userId, productId, r.quantity)

    @DeleteMapping("/cart/items/{productId}")
    fun remove(@RequestHeader(USER_HEADER) userId: Long, @PathVariable productId: Long) = removeCartItem(userId, productId)

    @PostMapping("/orders")
    fun place(@RequestHeader(USER_HEADER) userId: Long) = PlacedOrderResponse(placeOrder(userId))

    @GetMapping("/orders/{orderId}")
    fun order(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long) = OrderResponse.from(getOrder(orderId, userId))

    @PostMapping("/orders/{orderId}/payments/prepare")
    fun prepare(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @RequestBody r: PreparePaymentRequest) =
        preparePayment(orderId, userId, r.userCouponId).let { ResponseEntity.status(it.status).body(PaymentResponse.from(it)) }

    @PostMapping("/orders/{orderId}/payments/confirm")
    fun confirm(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @RequestBody r: ConfirmPaymentRequest) =
        confirmPayment(orderId, userId, r.paymentAttemptId, r.paymentKey, r.amount).let { ResponseEntity.status(it.status).body(PaymentResponse.from(it)) }

    @PostMapping("/orders/{orderId}/payments/{attemptId}/abandon")
    fun abandon(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @PathVariable attemptId: String) = abandonPayment(orderId, userId, attemptId)

    @PostMapping("/orders/{orderId}/cancel")
    fun cancel(@RequestHeader(USER_HEADER) userId: Long, @PathVariable orderId: Long, @RequestBody r: CancelOrderRequest) =
        RefundResponse(cancelOrder(orderId, userId, r.quantities, CancelFault.CUSTOMER))
}
