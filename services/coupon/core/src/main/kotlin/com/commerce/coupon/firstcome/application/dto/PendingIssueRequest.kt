package com.commerce.coupon.firstcome.application.dto

data class PendingIssueRequest(val streamId: String, val command: IssueFirstComeCommand)
