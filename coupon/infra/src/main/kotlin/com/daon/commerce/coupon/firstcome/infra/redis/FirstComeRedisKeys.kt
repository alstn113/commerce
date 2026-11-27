package com.daon.commerce.coupon.firstcome.infra.redis

object FirstComeRedisKeys {
    fun limit(templateId: Long): String {
        return keyOf(templateId, "max")
    }

    fun takenCount(templateId: Long): String {
        return keyOf(templateId, "count")
    }

    fun queue(templateId: Long): String {
        return keyOf(templateId, "queue")
    }

    fun passes(templateId: Long): String {
        return keyOf(templateId, "passes")
    }

    fun admit(templateId: Long): String {
        return keyOf(templateId, "admit")
    }

    fun sequence(templateId: Long): String {
        return keyOf(templateId, "seq")
    }

    fun entries(templateId: Long): String {
        return keyOf(templateId, "entries")
    }

    private fun keyOf(
        templateId: Long,
        name: String,
    ): String {
        return "fc:{$templateId}:$name"
    }
}
