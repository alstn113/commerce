package com.commerce.coupon.firstcome.application

import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResultQuery
import org.springframework.stereotype.Service

@Service
class GetFirstComeIssueResultService(private val firstComeIssueResultRepository: FirstComeIssueResultRepository) {
    operator fun invoke(query: FirstComeIssueResultQuery): FirstComeIssueResult? {
        return firstComeIssueResultRepository.find(templateId = query.templateId, userId = query.userId)
    }
}
