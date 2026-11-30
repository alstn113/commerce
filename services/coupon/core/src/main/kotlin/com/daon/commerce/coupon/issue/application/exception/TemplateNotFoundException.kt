package com.daon.commerce.coupon.issue.application.exception

import com.daon.commerce.coupon.common.application.exception.BaseException

class TemplateNotFoundException(templateId: Long) : BaseException("template $templateId")
