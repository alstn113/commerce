package com.commerce.order.cart.presentation.api

import com.commerce.order.cart.application.AddCartItemService
import com.commerce.order.cart.application.ChangeCartItemQuantityService
import com.commerce.order.cart.application.GetCartService
import com.commerce.order.cart.application.RemoveCartItemService
import com.commerce.order.cart.application.dto.CartQuery
import com.commerce.order.cart.application.dto.RemoveCartItemCommand
import com.commerce.order.cart.presentation.api.dto.AddCartItemRequest
import com.commerce.order.cart.presentation.api.dto.CartLineResponse
import com.commerce.order.cart.presentation.api.dto.ChangeCartItemQuantityRequest
import com.commerce.order.common.presentation.api.CurrentUserId
import com.commerce.order.config.ApiOnly
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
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
    @GetMapping("/api/v1/cart")
    fun cart(@CurrentUserId userId: Long): ResponseEntity<List<CartLineResponse>> {
        val query = CartQuery(userId)
        val lines = getCartService(query)
        val response = lines.map { line -> CartLineResponse.from(line) }
        return ResponseEntity
            .ok()
            .body(response)
    }

    @PostMapping("/api/v1/cart/items/{skuId}")
    fun add(
        @CurrentUserId userId: Long,
        @PathVariable skuId: Long,
        @Valid @RequestBody request: AddCartItemRequest,
    ): ResponseEntity<Void> {
        val command = request.toCommand(
            userId = userId,
            skuId = skuId,
        )
        addCartItemService(command)
        return ResponseEntity
            .ok()
            .build()
    }

    @PutMapping("/api/v1/cart/items/{skuId}")
    fun set(
        @CurrentUserId userId: Long,
        @PathVariable skuId: Long,
        @RequestBody request: ChangeCartItemQuantityRequest,
    ): ResponseEntity<Void> {
        val command = request.toCommand(
            userId = userId,
            skuId = skuId,
        )
        changeCartItemQuantityService(command)
        return ResponseEntity
            .ok()
            .build()
    }

    @DeleteMapping("/api/v1/cart/items/{skuId}")
    fun remove(@CurrentUserId userId: Long, @PathVariable skuId: Long): ResponseEntity<Void> {
        val command = RemoveCartItemCommand(
            userId = userId,
            skuId = skuId,
        )
        removeCartItemService(command)
        return ResponseEntity
            .ok()
            .build()
    }
}
