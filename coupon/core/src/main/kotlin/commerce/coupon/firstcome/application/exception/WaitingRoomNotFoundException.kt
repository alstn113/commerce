package commerce.coupon.firstcome.application.exception

import commerce.coupon.common.application.exception.BaseException

class WaitingRoomNotFoundException(templateId: Long) : BaseException("template $templateId has no waiting room")
