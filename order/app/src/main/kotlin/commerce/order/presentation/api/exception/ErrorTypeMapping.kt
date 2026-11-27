package commerce.order.presentation.api.exception

import commerce.order.application.exception.AttemptInProgressException
import commerce.order.application.exception.AttemptNotFoundException
import commerce.order.application.exception.BadCancelQuantityException
import commerce.order.application.exception.BaseException
import commerce.order.application.exception.CancelNeedsReviewException
import commerce.order.application.exception.CartEmptyException
import commerce.order.application.exception.NothingToCancelException
import commerce.order.application.exception.OrderExpiredException
import commerce.order.application.exception.OrderNotCancelableException
import commerce.order.application.exception.OrderNotFoundException
import commerce.order.application.exception.OrderNotPayableException
import commerce.order.application.exception.OutOfStockException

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
    }
    return ErrorType.INTERNAL_SERVER_ERROR
}
