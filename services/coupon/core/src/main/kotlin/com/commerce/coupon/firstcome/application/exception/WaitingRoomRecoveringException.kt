package com.commerce.coupon.firstcome.application.exception

import com.commerce.coupon.common.application.exception.BaseException

class WaitingRoomRecoveringException(templateId: Long) :
    BaseException("waiting room of template $templateId is recovering")
