package com.commerce.coupon.firstcome.application.exception

import com.commerce.coupon.common.application.exception.BaseException

class NotFirstComeException(templateId: Long) : BaseException("template $templateId is not an open first-come event")
