package com.commerce.coupon.firstcome.application.exception

import com.commerce.coupon.common.application.exception.BaseException

class WaitingRoomNotFoundException(templateId: Long) : BaseException("template $templateId has no waiting room")
