package com.daon.commerce.coupon.common.domain

fun issueKeyOf(
    userId: Long,
    templateId: Long,
): String {
    return "$userId:$templateId"
}
