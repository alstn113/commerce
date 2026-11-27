package com.daon.commerce.coupon.common.presentation.api.exception

import com.daon.commerce.coupon.common.application.exception.BaseException
import com.daon.commerce.coupon.common.application.exception.CouponSoldOutException
import com.daon.commerce.coupon.firstcome.application.exception.AlreadyEnteredException
import com.daon.commerce.coupon.firstcome.application.exception.EntryAcceptUnavailableException
import com.daon.commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import com.daon.commerce.coupon.firstcome.application.exception.NotAdmittedException
import com.daon.commerce.coupon.firstcome.application.exception.NotFirstComeException
import com.daon.commerce.coupon.firstcome.application.exception.WaitingRoomNotFoundException
import com.daon.commerce.coupon.firstcome.application.exception.WaitingRoomRecoveringException
import com.daon.commerce.coupon.firstcome.application.exception.WaitingRoomUnavailableException
import com.daon.commerce.coupon.issue.application.exception.CouponAlreadyIssuedException
import com.daon.commerce.coupon.issue.application.exception.FirstComeEntryRequiredException
import com.daon.commerce.coupon.issue.application.exception.TemplateNotFoundException
import com.daon.commerce.coupon.usage.application.exception.UsageNotFoundException

fun errorTypeOf(exception: BaseException): ErrorType {
    return when (exception) {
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
        else -> ErrorType.INTERNAL_SERVER_ERROR
    }
}
