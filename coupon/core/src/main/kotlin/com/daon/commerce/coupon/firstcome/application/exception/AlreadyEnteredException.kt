package com.daon.commerce.coupon.firstcome.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class AlreadyEnteredException(
    templateId: Long,
    userId: Long,
) : BaseException("user $userId already entered template $templateId")
