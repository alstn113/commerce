package com.commerce.coupon.usage.application.exception

import com.commerce.coupon.common.application.exception.BaseException

class UsageNotFoundException(usageId: String?, paymentAttemptId: String?) :
    BaseException("usage $usageId attempt $paymentAttemptId")
