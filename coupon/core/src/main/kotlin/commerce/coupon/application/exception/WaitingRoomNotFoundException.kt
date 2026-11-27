package commerce.coupon.application.exception

class WaitingRoomNotFoundException(templateId: Long) : BaseException("template $templateId has no waiting room")
