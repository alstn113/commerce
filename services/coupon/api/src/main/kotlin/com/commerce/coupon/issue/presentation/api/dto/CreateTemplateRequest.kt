package com.commerce.coupon.issue.presentation.api.dto

import com.commerce.coupon.common.domain.DiscountPolicy
import com.commerce.coupon.issue.application.dto.CreateTemplateCommand
import com.fasterxml.jackson.annotation.JsonIgnore
import jakarta.validation.constraints.AssertTrue
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size

data class CreateTemplateRequest(
    @field:NotBlank
    @field:Size(max = MAX_NAME_LENGTH)
    val name: String,
    @field:Pattern(regexp = DiscountPolicy.TYPE_PATTERN)
    val discountType: String,
    @field:Positive
    val discountValue: Long,
    @field:Positive
    val maxDiscount: Long? = null,
    @field:PositiveOrZero
    val minOrderAmount: Long,
    @field:Positive
    val maxIssueCount: Int,
    @field:Positive
    @field:Max(MAX_VALID_DAYS)
    val validDays: Int,
    val firstCome: Boolean = false,
    val waitingRoom: Boolean = false,
) {
    @get:JsonIgnore
    @get:AssertTrue
    val isDiscountValueWithinLimit: Boolean
        get() {
            return discountType != DiscountPolicy.RATE || discountValue <= DiscountPolicy.MAX_RATE_PERCENT
        }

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

    companion object {
        private const val MAX_NAME_LENGTH = 100
        private const val MAX_VALID_DAYS = 365L
    }
}
