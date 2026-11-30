package com.commerce.order.checkout.presentation.api

import com.commerce.order.checkout.application.CreateCheckoutService
import com.commerce.order.checkout.application.GetCheckoutService
import com.commerce.order.checkout.application.PlaceCheckoutOrderService
import com.commerce.order.checkout.application.SelectCheckoutCouponService
import com.commerce.order.checkout.application.dto.CheckoutQuery
import com.commerce.order.checkout.presentation.api.dto.CheckoutResponse
import com.commerce.order.checkout.presentation.api.dto.CreateCheckoutRequest
import com.commerce.order.checkout.presentation.api.dto.PlaceCheckoutOrderRequest
import com.commerce.order.checkout.presentation.api.dto.PlaceCheckoutOrderResponse
import com.commerce.order.checkout.presentation.api.dto.SelectCheckoutCouponRequest
import com.commerce.order.common.presentation.api.CurrentUserId
import com.commerce.order.config.ApiOnly
import com.commerce.order.config.OpenApiConfig
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.USER_JWT)
@ApiOnly
class CheckoutController(
    private val createCheckoutService: CreateCheckoutService,
    private val selectCheckoutCouponService: SelectCheckoutCouponService,
    private val getCheckoutService: GetCheckoutService,
    private val placeCheckoutOrderService: PlaceCheckoutOrderService,
) {
    @Operation(
        summary = "주문서 만들기",
        description = "장바구니에서 고른 SKU(skuIds의 중복은 하나로 셈)의 품목·단가·수량을 주문서에 얼려 둡니다. " +
            "재고와 쿠폰은 잡지 않고, 쓸 수 있는 쿠폰과 쿠폰별 할인 금액을 함께 돌려줍니다. " +
            "쿠폰 서비스를 쓸 수 없으면 couponsAvailable이 false이고 쿠폰 없이 금액을 냅니다.",
    )
    @ApiResponse(responseCode = "201", description = "주문서를 만들었습니다. 본문의 checkoutId로 쿠폰을 고르고 결제하기를 합니다.")
    @ApiResponse(
        responseCode = "400",
        description = "고른 줄이 없거나(CART_EMPTY) 장바구니에 없는 SKU가 섞였습니다(SELECTED_ITEM_NOT_IN_CART).",
    )
    @ApiResponse(
        responseCode = "409",
        description = "판매 중이 아닌 줄이 있거나(SKU_UNAVAILABLE) 줄·수량 한도를 넘습니다(CART_LIMIT_EXCEEDED).",
    )
    @PostMapping("/api/v1/checkouts")
    fun create(
        @CurrentUserId userId: Long,
        @RequestBody request: CreateCheckoutRequest,
    ): ResponseEntity<CheckoutResponse> {
        val command = request.toCommand(userId)
        val result = createCheckoutService(command)
        val response = CheckoutResponse.from(result)
        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(response)
    }

    @Operation(
        summary = "주문서의 쿠폰 고르기",
        description = "userCouponId가 null이면 쿠폰을 뺍니다. 쿠폰을 잡지는 않고 할인 금액만 다시 계산해 주문서에 저장합니다.",
    )
    @ApiResponse(responseCode = "200", description = "쿠폰과 결제 금액을 바꿨습니다.")
    @ApiResponse(responseCode = "404", description = "내 주문서가 아닙니다(CHECKOUT_NOT_FOUND).")
    @ApiResponse(responseCode = "409", description = "이미 주문했거나(CHECKOUT_ALREADY_ORDERED) 만료됐습니다(CHECKOUT_EXPIRED).")
    @ApiResponse(responseCode = "422", description = "이 주문서에 쓸 수 없는 쿠폰입니다(COUPON_NOT_APPLICABLE).")
    @ApiResponse(responseCode = "503", description = "쿠폰 서비스를 쓸 수 없습니다(COUPON_UNAVAILABLE).")
    @PutMapping("/api/v1/checkouts/{checkoutId}/coupon")
    fun selectCoupon(
        @CurrentUserId userId: Long,
        @PathVariable checkoutId: Long,
        @RequestBody @Valid request: SelectCheckoutCouponRequest,
    ): ResponseEntity<CheckoutResponse> {
        val command = request.toCommand(
            userId = userId,
            checkoutId = checkoutId,
        )
        val result = selectCheckoutCouponService(command)
        val response = CheckoutResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(
        summary = "주문서 조회",
        description = "얼려 둔 값과 지금의 가격·판매 상태를 비교해 priceChanged·purchasable로 알려 줍니다. " +
            "status는 OPEN·ORDERED·EXPIRED이고 ORDERED면 orderId가 있습니다.",
    )
    @ApiResponse(responseCode = "200", description = "주문서입니다.")
    @ApiResponse(responseCode = "404", description = "내 주문서가 아닙니다(CHECKOUT_NOT_FOUND).")
    @GetMapping("/api/v1/checkouts/{checkoutId}")
    fun checkout(@CurrentUserId userId: Long, @PathVariable checkoutId: Long): ResponseEntity<CheckoutResponse> {
        val query = CheckoutQuery(
            userId = userId,
            checkoutId = checkoutId,
        )
        val result = getCheckoutService(query)
        val response = CheckoutResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(
        summary = "결제하기: 주문서로 주문을 만들고 결제를 준비",
        description = "얼려 둔 주문서의 품목으로 주문을 만들고(재고 차감, 결제 대기 중이던 이전 주문은 대체) 주문서에서 고른 쿠폰으로 " +
            "결제를 준비합니다. 주문서 하나에 주문은 하나라서 같은 요청을 다시 보내면 새 주문 없이 같은 orderId와 " +
            "(아직 쓸 수 있는) 같은 attemptId·amount를 돌려줍니다. 결제 준비가 실패해도(쿠폰 거절 등) 주문은 이미 만들어졌으므로 " +
            "본문에 orderId가 있고 준비만 POST /api/v1/orders/{orderId}/payments/prepare로 다시 합니다.",
    )
    @ApiResponse(
        responseCode = "200",
        description = "주문을 만들었고 결제를 준비했습니다. 본문의 attemptId와 amount로 PG 결제를 진행한 뒤 승인(confirm)을 요청합니다.",
    )
    @ApiResponse(
        responseCode = "409",
        description = "expectedAmount가 주문서의 결제 금액과 다르거나(CHECKOUT_AMOUNT_MISMATCH) 얼린 가격과 지금 가격이 다르거나" +
            "(CHECKOUT_PRICE_CHANGED) 주문서가 만료됐습니다(CHECKOUT_EXPIRED). 주문서를 다시 만들어 보여 줍니다. " +
            "재고 부족(OUT_OF_STOCK)·판매 중지(SKU_UNAVAILABLE)도 409입니다.",
    )
    @ApiResponse(responseCode = "422", description = "쿠폰 할인 뒤 결제 금액이 0원 이하이거나 쿠폰을 거절했습니다(결제 준비와 같은 code).")
    @ApiResponse(responseCode = "503", description = "쿠폰 서비스를 쓸 수 없습니다(COUPON_UNAVAILABLE). 주문은 만들어졌습니다.")
    @PostMapping("/api/v1/checkouts/{checkoutId}/orders")
    fun placeOrder(
        @CurrentUserId userId: Long,
        @PathVariable checkoutId: Long,
        @RequestBody @Valid request: PlaceCheckoutOrderRequest,
    ): ResponseEntity<PlaceCheckoutOrderResponse> {
        val command = request.toCommand(
            userId = userId,
            checkoutId = checkoutId,
        )
        val result = placeCheckoutOrderService(command)
        val response = PlaceCheckoutOrderResponse.from(result)
        return ResponseEntity
            .status(response.status)
            .body(response)
    }
}
