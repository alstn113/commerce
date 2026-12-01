package com.commerce.coupon.issue.application.dto

data class CreateTemplateCommand(
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long?,
    val minOrderAmount: Long,
    val maxIssueCount: Int,
    val validDays: Int,
    val firstCome: Boolean,
    val waitingRoom: Boolean,
)
