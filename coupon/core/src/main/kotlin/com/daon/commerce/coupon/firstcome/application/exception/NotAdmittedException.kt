package com.daon.commerce.coupon.firstcome.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class NotAdmittedException(
    templateId: Long,
    userId: Long,
) : BaseException("user $userId has no pass for template $templateId")
