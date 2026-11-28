package com.daon.commerce.order.common.presentation.api.exception

import com.daon.commerce.order.cancel.application.exception.BadCancelQuantityException
import com.daon.commerce.order.cancel.application.exception.CancelNeedsReviewException
import com.daon.commerce.order.cancel.application.exception.NothingToCancelException
import com.daon.commerce.order.cancel.application.exception.OrderNotCancelableException
import com.daon.commerce.order.cart.application.exception.CartLimitExceededException
import com.daon.commerce.order.common.application.exception.BaseException
import com.daon.commerce.order.ordering.application.exception.CartEmptyException
import com.daon.commerce.order.ordering.application.exception.InvalidOrderListQueryException
import com.daon.commerce.order.ordering.application.exception.InvalidProductSalesQueryException
import com.daon.commerce.order.ordering.application.exception.OrderListTimeoutException
import com.daon.commerce.order.ordering.application.exception.OrderNotFoundException
import com.daon.commerce.order.ordering.application.exception.OutOfStockException
import com.daon.commerce.order.ordering.application.exception.ProductSalesBusyException
import com.daon.commerce.order.ordering.application.exception.ProductSalesTimeoutException
import com.daon.commerce.order.payment.application.exception.AttemptInProgressException
import com.daon.commerce.order.payment.application.exception.AttemptNotFoundException
import com.daon.commerce.order.payment.application.exception.OrderExpiredException
import com.daon.commerce.order.payment.application.exception.OrderNotPayableException
import com.daon.commerce.order.payment.application.exception.PgUnavailableException
import com.daon.commerce.order.product.application.exception.InvalidSkuOptionsException
import com.daon.commerce.order.product.application.exception.InvalidSkuStatusException
import com.daon.commerce.order.product.application.exception.LastSkuRequiredException
import com.daon.commerce.order.product.application.exception.ProductNotFoundException
import com.daon.commerce.order.product.application.exception.ProductReadBusyException
import com.daon.commerce.order.product.application.exception.ProductReadTimeoutException
import com.daon.commerce.order.product.application.exception.ProductVersionConflictException
import com.daon.commerce.order.product.application.exception.SkuLimitExceededException
import com.daon.commerce.order.product.application.exception.SkuNotFoundException
import com.daon.commerce.order.product.application.exception.SkuOptionConflictException
import com.daon.commerce.order.product.application.exception.SkuUnavailableException

fun errorTypeOf(exception: BaseException): ErrorType {
    when (exception) {
        is CartEmptyException -> return ErrorType.CART_EMPTY
        is OutOfStockException -> return ErrorType.OUT_OF_STOCK
        is OrderNotFoundException -> return ErrorType.ORDER_NOT_FOUND
        is OrderNotPayableException -> return ErrorType.ORDER_NOT_PAYABLE
        is OrderExpiredException -> return ErrorType.ORDER_EXPIRED
        is AttemptInProgressException -> return ErrorType.ATTEMPT_IN_PROGRESS
        is AttemptNotFoundException -> return ErrorType.ATTEMPT_NOT_FOUND
        is OrderNotCancelableException -> return ErrorType.ORDER_NOT_CANCELABLE
        is BadCancelQuantityException -> return ErrorType.BAD_CANCEL_QUANTITY
        is NothingToCancelException -> return ErrorType.NOTHING_TO_CANCEL
        is CancelNeedsReviewException -> return ErrorType.CANCEL_NEEDS_REVIEW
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
