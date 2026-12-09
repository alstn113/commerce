package com.commerce.coupon.firstcome.application

import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResultQuery
import org.springframework.stereotype.Service

@Service
class GetFirstComeIssueResultService(private val firstComeIssueResultCache: FirstComeIssueResultCache) {
    operator fun invoke(query: FirstComeIssueResultQuery): FirstComeIssueResult? {
        return firstComeIssueResultCache.find(templateId = query.templateId, userId = query.userId)
    }
}
