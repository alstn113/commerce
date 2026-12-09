package com.commerce.coupon.firstcome.application.exception

import com.commerce.coupon.common.application.exception.BaseException

class IssueRequestAcceptanceUnavailableException(cause: Throwable) :
    BaseException("Kafka acknowledgement for the first-come issue request was not confirmed", cause)
