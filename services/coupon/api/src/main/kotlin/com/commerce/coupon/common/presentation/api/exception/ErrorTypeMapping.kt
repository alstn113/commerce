package com.commerce.coupon.common.presentation.api.exception

import com.commerce.coupon.common.application.exception.BaseException
import com.commerce.coupon.common.application.exception.CouponSoldOutException
import com.commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import com.commerce.coupon.firstcome.application.exception.IssueRequestAcceptanceUnavailableException
import com.commerce.coupon.firstcome.application.exception.NotFirstComeException
import com.commerce.coupon.issue.application.exception.CouponAlreadyIssuedException
import com.commerce.coupon.issue.application.exception.FirstComeIssueRequestRequiredException
import com.commerce.coupon.issue.application.exception.TemplateNotFoundException
import com.commerce.coupon.usage.application.exception.UsageNotFoundException

fun errorTypeOf(exception: BaseException): ErrorType? {
    return when (exception) {
        is TemplateNotFoundException -> ErrorType.TEMPLATE_NOT_FOUND
        is FirstComeIssueRequestRequiredException -> ErrorType.USE_FIRST_COME_ENTRY
        is CouponAlreadyIssuedException -> ErrorType.ALREADY_ISSUED
        is CouponSoldOutException -> ErrorType.SOLD_OUT
        is FirstComeGateUnavailableException -> ErrorType.GATE_UNAVAILABLE
        is NotFirstComeException -> ErrorType.NOT_FIRST_COME
        is IssueRequestAcceptanceUnavailableException -> ErrorType.ACCEPT_UNAVAILABLE
        is UsageNotFoundException -> ErrorType.USAGE_NOT_FOUND
        else -> null
    }
}
