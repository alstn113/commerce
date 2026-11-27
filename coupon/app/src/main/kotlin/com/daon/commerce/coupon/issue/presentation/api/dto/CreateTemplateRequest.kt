package com.daon.commerce.coupon.issue.presentation.api.dto

import com.daon.commerce.coupon.issue.application.dto.CreateTemplateCommand

data class CreateTemplateRequest(
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long? = null,
    val minOrderAmount: Long,
    val maxIssueCount: Int,
    val validDays: Int,
    val firstCome: Boolean = false,
    val waitingRoom: Boolean = false,
) {
    fun toCommand(): CreateTemplateCommand {
        return CreateTemplateCommand(
            name = name,
            discountType = discountType,
            discountValue = discountValue,
            maxDiscount = maxDiscount,
            minOrderAmount = minOrderAmount,
            maxIssueCount = maxIssueCount,
            validDays = validDays,
            firstCome = firstCome,
            waitingRoom = waitingRoom,
        )
    }
}
