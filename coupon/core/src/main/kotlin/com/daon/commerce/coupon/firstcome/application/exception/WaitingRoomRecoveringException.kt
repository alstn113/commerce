package com.daon.commerce.coupon.firstcome.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class WaitingRoomRecoveringException(templateId: Long) :
    BaseException("waiting room of template $templateId is recovering")
