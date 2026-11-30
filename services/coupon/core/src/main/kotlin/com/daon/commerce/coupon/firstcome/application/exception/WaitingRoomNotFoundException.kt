package com.daon.commerce.coupon.firstcome.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class WaitingRoomNotFoundException(templateId: Long) : BaseException("template $templateId has no waiting room")
