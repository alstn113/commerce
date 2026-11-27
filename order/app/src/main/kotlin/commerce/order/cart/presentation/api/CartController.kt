package commerce.order.cart.presentation.api

import commerce.order.cart.application.AddCartItemService
import commerce.order.cart.application.ChangeCartItemQuantityService
import commerce.order.cart.application.GetCartService
import commerce.order.cart.application.RemoveCartItemService
import commerce.order.cart.presentation.api.dto.AddCartItemRequest
import commerce.order.cart.presentation.api.dto.ChangeCartItemQuantityRequest
import commerce.order.common.presentation.api.USER_HEADER
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

@RestController
class CartController(
    private val getCart: GetCartService,
    private val addCartItem: AddCartItemService,
    private val changeCartItemQuantity: ChangeCartItemQuantityService,
    private val removeCartItem: RemoveCartItemService,
) {
    @GetMapping("/cart")
    fun cart(@RequestHeader(USER_HEADER) userId: Long) = getCart(userId)

    @PostMapping("/cart/items/{productId}")
    fun add(@RequestHeader(USER_HEADER) userId: Long, @PathVariable productId: Long, @RequestBody r: AddCartItemRequest) = addCartItem(userId, productId, r.quantity)

    @PutMapping("/cart/items/{productId}")
    fun set(@RequestHeader(USER_HEADER) userId: Long, @PathVariable productId: Long, @RequestBody r: ChangeCartItemQuantityRequest) = changeCartItemQuantity(userId, productId, r.quantity)

    @DeleteMapping("/cart/items/{productId}")
    fun remove(@RequestHeader(USER_HEADER) userId: Long, @PathVariable productId: Long) = removeCartItem(userId, productId)
}
