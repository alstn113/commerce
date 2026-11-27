package commerce.order.cart.presentation.api

import commerce.order.cart.application.AddCartItemService
import commerce.order.cart.application.ChangeCartItemQuantityService
import commerce.order.cart.application.GetCartService
import commerce.order.cart.application.RemoveCartItemService
import commerce.order.cart.application.dto.CartQuery
import commerce.order.cart.application.dto.RemoveCartItemCommand
import commerce.order.cart.presentation.api.dto.AddCartItemRequest
import commerce.order.cart.presentation.api.dto.CartLineResponse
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
    private val getCartService: GetCartService,
    private val addCartItemService: AddCartItemService,
    private val changeCartItemQuantityService: ChangeCartItemQuantityService,
    private val removeCartItemService: RemoveCartItemService,
) {
    @GetMapping("/cart")
    fun cart(@RequestHeader(USER_HEADER) userId: Long): List<CartLineResponse> {
        return getCartService(CartQuery(userId)).map { line -> CartLineResponse.from(line) }
    }

    @PostMapping("/cart/items/{productId}")
    fun add(
        @RequestHeader(USER_HEADER) userId: Long,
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
        @RequestHeader(USER_HEADER) userId: Long,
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
        @RequestHeader(USER_HEADER) userId: Long,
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
