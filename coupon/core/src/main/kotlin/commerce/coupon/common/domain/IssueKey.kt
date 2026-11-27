package commerce.coupon.common.domain

/** 1인 1장 업무 키. 보상 쿠폰은 키가 없습니다(51 §2). */
fun issueKeyOf(userId: Long, templateId: Long) = "$userId:$templateId"
