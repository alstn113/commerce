package com.commerce.order.common.presentation.api.exception

import com.commerce.order.cancel.application.exception.CancelNeedsReviewException
import com.commerce.order.cancel.application.exception.IdempotencyKeyReusedException
import com.commerce.order.cancel.application.exception.InvalidCancelQuantityException
import com.commerce.order.cancel.application.exception.NothingToCancelException
import com.commerce.order.cancel.application.exception.OrderNotCancelableException
import com.commerce.order.cart.application.exception.CartLimitExceededException
import com.commerce.order.checkout.application.exception.CheckoutAlreadyOrderedException
import com.commerce.order.checkout.application.exception.CheckoutAmountMismatchException
import com.commerce.order.checkout.application.exception.CheckoutCouponUnavailableException
import com.commerce.order.checkout.application.exception.CheckoutExpiredException
import com.commerce.order.checkout.application.exception.CheckoutNotFoundException
import com.commerce.order.checkout.application.exception.CouponNotApplicableException
import com.commerce.order.common.application.exception.BaseException
import com.commerce.order.ordering.application.exception.CartEmptyException
import com.commerce.order.ordering.application.exception.InvalidOrderListQueryException
import com.commerce.order.ordering.application.exception.InvalidProductSalesQueryException
import com.commerce.order.ordering.application.exception.OrderListTimeoutException
import com.commerce.order.ordering.application.exception.OrderNotFoundException
import com.commerce.order.ordering.application.exception.OutOfStockException
import com.commerce.order.ordering.application.exception.PriceChangedException
import com.commerce.order.ordering.application.exception.ProductSalesBusyException
import com.commerce.order.ordering.application.exception.ProductSalesTimeoutException
import com.commerce.order.ordering.application.exception.SelectedItemNotInCartException
import com.commerce.order.payment.application.exception.AttemptInProgressException
import com.commerce.order.payment.application.exception.AttemptNotFoundException
import com.commerce.order.payment.application.exception.OrderExpiredException
import com.commerce.order.payment.application.exception.OrderNotPayableException
import com.commerce.order.payment.application.exception.PgUnavailableException
import com.commerce.order.product.application.exception.InvalidSkuOptionsException
import com.commerce.order.product.application.exception.InvalidSkuStatusException
import com.commerce.order.product.application.exception.LastSkuRequiredException
import com.commerce.order.product.application.exception.ProductNotFoundException
import com.commerce.order.product.application.exception.ProductReadBusyException
import com.commerce.order.product.application.exception.ProductReadTimeoutException
import com.commerce.order.product.application.exception.ProductVersionConflictException
import com.commerce.order.product.application.exception.SkuLimitExceededException
import com.commerce.order.product.application.exception.SkuNotFoundException
import com.commerce.order.product.application.exception.SkuOptionConflictException
import com.commerce.order.product.application.exception.SkuUnavailableException

fun errorTypeOf(exception: BaseException): ErrorType {
    when (exception) {
        is CartEmptyException -> return ErrorType.CART_EMPTY
        is SelectedItemNotInCartException -> return ErrorType.SELECTED_ITEM_NOT_IN_CART
        is OutOfStockException -> return ErrorType.OUT_OF_STOCK
        is CheckoutNotFoundException -> return ErrorType.CHECKOUT_NOT_FOUND
        is CheckoutExpiredException -> return ErrorType.CHECKOUT_EXPIRED
        is CheckoutAlreadyOrderedException -> return ErrorType.CHECKOUT_ALREADY_ORDERED
        is PriceChangedException -> return ErrorType.CHECKOUT_PRICE_CHANGED
        is CheckoutAmountMismatchException -> return ErrorType.CHECKOUT_AMOUNT_MISMATCH
        is CouponNotApplicableException -> return ErrorType.COUPON_NOT_APPLICABLE
        is CheckoutCouponUnavailableException -> return ErrorType.COUPON_UNAVAILABLE
        is OrderNotFoundException -> return ErrorType.ORDER_NOT_FOUND
        is OrderNotPayableException -> return ErrorType.ORDER_NOT_PAYABLE
        is OrderExpiredException -> return ErrorType.ORDER_EXPIRED
        is AttemptInProgressException -> return ErrorType.ATTEMPT_IN_PROGRESS
        is AttemptNotFoundException -> return ErrorType.ATTEMPT_NOT_FOUND
        is OrderNotCancelableException -> return ErrorType.ORDER_NOT_CANCELABLE
        is InvalidCancelQuantityException -> return ErrorType.BAD_CANCEL_QUANTITY
        is NothingToCancelException -> return ErrorType.NOTHING_TO_CANCEL
        is CancelNeedsReviewException -> return ErrorType.CANCEL_NEEDS_REVIEW
        is IdempotencyKeyReusedException -> return ErrorType.IDEMPOTENCY_KEY_REUSED
        is PgUnavailableException -> return ErrorType.PG_UNAVAILABLE
        is InvalidOrderListQueryException -> return ErrorType.INVALID_ORDER_LIST_QUERY
        is OrderListTimeoutException -> return ErrorType.ORDER_LIST_TIMEOUT
        is InvalidProductSalesQueryException -> return ErrorType.INVALID_PRODUCT_SALES_QUERY
        is ProductSalesBusyException -> return ErrorType.PRODUCT_SALES_BUSY
        is ProductSalesTimeoutException -> return ErrorType.PRODUCT_SALES_TIMEOUT
        is ProductNotFoundException -> return ErrorType.PRODUCT_NOT_FOUND
        is ProductVersionConflictException -> return ErrorType.PRODUCT_VERSION_CONFLICT
        is SkuUnavailableException -> return ErrorType.SKU_UNAVAILABLE
        is CartLimitExceededException -> return ErrorType.CART_LIMIT_EXCEEDED
        is InvalidSkuOptionsException -> return ErrorType.INVALID_SKU_OPTIONS
        is InvalidSkuStatusException -> return ErrorType.INVALID_SKU_STATUS
        is SkuNotFoundException -> return ErrorType.SKU_NOT_FOUND
        is SkuOptionConflictException -> return ErrorType.SKU_OPTION_CONFLICT
        is SkuLimitExceededException -> return ErrorType.SKU_LIMIT_EXCEEDED
        is LastSkuRequiredException -> return ErrorType.LAST_SKU_REQUIRED
        is ProductReadBusyException -> return ErrorType.PRODUCT_READ_BUSY
        is ProductReadTimeoutException -> return ErrorType.PRODUCT_READ_TIMEOUT
    }
    return ErrorType.INTERNAL_SERVER_ERROR
}
