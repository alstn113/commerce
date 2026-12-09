package com.commerce.coupon.issue.application.exception

import com.commerce.coupon.common.application.exception.BaseException

class FirstComeIssueRequestRequiredException(templateId: Long) : BaseException("template $templateId is first-come")
