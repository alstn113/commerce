package com.commerce.coupon.issue.application.exception

import com.commerce.coupon.common.application.exception.BaseException

class FirstComeEntryRequiredException(templateId: Long) : BaseException("template $templateId is first-come")
