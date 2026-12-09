package com.commerce.coupon.firstcome.infra.redis

object FirstComeRedisKeys {
    fun limit(templateId: Long): String {
        return keyOf(templateId, "max")
    }

    fun takenCount(templateId: Long): String {
        return keyOf(templateId, "count")
    }

    fun entries(templateId: Long): String {
        return keyOf(templateId, "entries")
    }

    fun issueRequests(templateId: Long): String {
        return keyOf(templateId, "issue-requests")
    }

    fun result(templateId: Long, userId: Long): String {
        return "fc:result:$templateId:$userId"
    }

    private fun keyOf(templateId: Long, name: String): String {
        return "fc:{$templateId}:$name"
    }
}
