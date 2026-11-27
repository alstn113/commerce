package commerce.coupon.application.exception

class WaitingRoomRecoveringException(templateId: Long) : BaseException("waiting room of template $templateId is recovering")
