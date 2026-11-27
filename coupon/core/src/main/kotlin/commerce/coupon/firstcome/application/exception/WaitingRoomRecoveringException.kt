package commerce.coupon.firstcome.application.exception

import commerce.coupon.common.application.exception.BaseException

class WaitingRoomRecoveringException(templateId: Long) :
    BaseException("waiting room of template $templateId is recovering")
