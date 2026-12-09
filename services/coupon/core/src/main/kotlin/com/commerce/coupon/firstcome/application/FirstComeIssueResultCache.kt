package com.commerce.coupon.firstcome.application

import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult

interface FirstComeIssueResultCache {
    fun find(templateId: Long, userId: Long): FirstComeIssueResult?

    fun store(templateId: Long, userId: Long, result: FirstComeIssueResult)
}
