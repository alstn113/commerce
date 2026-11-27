package com.daon.commerce.coupon.issue.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class FirstComeEntryRequiredException(templateId: Long) : BaseException("template $templateId is first-come")
