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
@ApiOnly
class CheckoutController(
    private val createCheckoutService: CreateCheckoutService,
    private val selectCheckoutCouponService: SelectCheckoutCouponService,
    private val getCheckoutService: GetCheckoutService,
    private val placeCheckoutOrderService: PlaceCheckoutOrderService,
) {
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

    @PutMapping("/api/v1/checkouts/{checkoutId}/coupon")
    fun selectCoupon(
        @CurrentUserId userId: Long,
        @PathVariable checkoutId: Long,
        @Valid @RequestBody request: SelectCheckoutCouponRequest,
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

    @PostMapping("/api/v1/checkouts/{checkoutId}/orders")
    fun placeOrder(
        @CurrentUserId userId: Long,
        @PathVariable checkoutId: Long,
        @Valid @RequestBody request: PlaceCheckoutOrderRequest,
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
