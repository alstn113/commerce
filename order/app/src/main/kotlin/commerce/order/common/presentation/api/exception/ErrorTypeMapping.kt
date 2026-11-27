package commerce.order.common.presentation.api.exception

import commerce.order.cancel.application.exception.BadCancelQuantityException
import commerce.order.cancel.application.exception.CancelNeedsReviewException
import commerce.order.cancel.application.exception.NothingToCancelException
import commerce.order.cancel.application.exception.OrderNotCancelableException
import commerce.order.common.application.exception.BaseException
import commerce.order.order.application.exception.CartEmptyException
import commerce.order.order.application.exception.OrderNotFoundException
import commerce.order.order.application.exception.OutOfStockException
import commerce.order.payment.application.exception.AttemptInProgressException
import commerce.order.payment.application.exception.AttemptNotFoundException
import commerce.order.payment.application.exception.OrderExpiredException
import commerce.order.payment.application.exception.OrderNotPayableException
import commerce.order.payment.application.exception.PgUnavailableException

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
    }
    return ErrorType.INTERNAL_SERVER_ERROR
}
