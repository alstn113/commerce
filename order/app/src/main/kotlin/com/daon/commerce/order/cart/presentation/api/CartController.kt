package com.daon.commerce.order.cart.presentation.api

import com.daon.commerce.order.cart.application.AddCartItemService
import com.daon.commerce.order.cart.application.ChangeCartItemQuantityService
import com.daon.commerce.order.cart.application.GetCartService
import com.daon.commerce.order.cart.application.RemoveCartItemService
import com.daon.commerce.order.cart.application.dto.CartQuery
import com.daon.commerce.order.cart.application.dto.RemoveCartItemCommand
import com.daon.commerce.order.cart.presentation.api.dto.AddCartItemRequest
import com.daon.commerce.order.cart.presentation.api.dto.CartLineResponse
import com.daon.commerce.order.cart.presentation.api.dto.ChangeCartItemQuantityRequest
import com.daon.commerce.order.common.presentation.api.CurrentUserId
import com.daon.commerce.order.config.ApiOnly
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class CartController(
    private val getCartService: GetCartService,
    private val addCartItemService: AddCartItemService,
    private val changeCartItemQuantityService: ChangeCartItemQuantityService,
    private val removeCartItemService: RemoveCartItemService,
) {
    @GetMapping("/cart")
    fun cart(@CurrentUserId userId: Long): List<CartLineResponse> {
        return getCartService(CartQuery(userId)).map { line -> CartLineResponse.from(line) }
    }

    @PostMapping("/cart/items/{productId}")
    fun add(
        @CurrentUserId userId: Long,
        @PathVariable productId: Long,
        @RequestBody request: AddCartItemRequest,
    ) {
        addCartItemService(
            request.toCommand(
                userId = userId,
                productId = productId,
            ),
        )
    }

    @PutMapping("/cart/items/{productId}")
    fun set(
        @CurrentUserId userId: Long,
        @PathVariable productId: Long,
        @RequestBody request: ChangeCartItemQuantityRequest,
    ) {
        changeCartItemQuantityService(
            request.toCommand(
                userId = userId,
                productId = productId,
            ),
        )
    }

    @DeleteMapping("/cart/items/{productId}")
    fun remove(
        @CurrentUserId userId: Long,
        @PathVariable productId: Long,
    ) {
        removeCartItemService(
            RemoveCartItemCommand(
                userId = userId,
                productId = productId,
            ),
        )
    }
}
