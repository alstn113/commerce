package commerce.coupon.firstcome.application.exception

import commerce.coupon.common.application.exception.BaseException

class AlreadyEnteredException(
    templateId: Long,
    userId: Long,
) : BaseException("user $userId already entered template $templateId")
