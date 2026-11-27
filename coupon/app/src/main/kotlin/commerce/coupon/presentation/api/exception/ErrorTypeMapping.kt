package commerce.coupon.presentation.api.exception

import commerce.coupon.application.exception.AlreadyEnteredException
import commerce.coupon.application.exception.BaseException
import commerce.coupon.application.exception.CouponAlreadyIssuedException
import commerce.coupon.application.exception.CouponSoldOutException
import commerce.coupon.application.exception.EntryAcceptUnavailableException
import commerce.coupon.application.exception.FirstComeEntryRequiredException
import commerce.coupon.application.exception.FirstComeGateUnavailableException
import commerce.coupon.application.exception.NotAdmittedException
import commerce.coupon.application.exception.NotFirstComeException
import commerce.coupon.application.exception.TemplateNotFoundException
import commerce.coupon.application.exception.UsageNotFoundException
import commerce.coupon.application.exception.WaitingRoomNotFoundException
import commerce.coupon.application.exception.WaitingRoomRecoveringException
import commerce.coupon.application.exception.WaitingRoomUnavailableException

fun errorTypeOf(exception: BaseException): ErrorType = when (exception) {
    is TemplateNotFoundException -> ErrorType.TEMPLATE_NOT_FOUND
    is FirstComeEntryRequiredException -> ErrorType.USE_FIRST_COME_ENTRY
    is CouponAlreadyIssuedException -> ErrorType.ALREADY_ISSUED
    is CouponSoldOutException -> ErrorType.SOLD_OUT
    is FirstComeGateUnavailableException -> ErrorType.GATE_UNAVAILABLE
    is NotFirstComeException -> ErrorType.NOT_FIRST_COME
    is NotAdmittedException -> ErrorType.NOT_ADMITTED
    is EntryAcceptUnavailableException -> ErrorType.ACCEPT_UNAVAILABLE
    is AlreadyEnteredException -> ErrorType.ALREADY_ENTERED
    is WaitingRoomUnavailableException -> ErrorType.QUEUE_UNAVAILABLE
    is WaitingRoomNotFoundException -> ErrorType.NO_WAITING_ROOM
    is WaitingRoomRecoveringException -> ErrorType.QUEUE_RECOVERING
    is UsageNotFoundException -> ErrorType.USAGE_NOT_FOUND
}
