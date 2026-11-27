package com.daon.commerce.coupon.issue.application.dto

data class CreateTemplateCommand(
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long? = null,
    val minOrderAmount: Long,
    val maxIssueCount: Int,
    val validDays: Int,
    val firstCome: Boolean = false,
    val waitingRoom: Boolean = false,
)
