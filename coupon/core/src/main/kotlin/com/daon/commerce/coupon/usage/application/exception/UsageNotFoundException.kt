package com.daon.commerce.coupon.usage.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class UsageNotFoundException(
    usageId: String?,
    paymentAttemptId: String?,
) : BaseException("usage $usageId attempt $paymentAttemptId")
