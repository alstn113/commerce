package com.daon.commerce.order.common.application.port

interface JobLockPort {
    fun runAlone(
        name: String,
        block: () -> Unit,
    ): Boolean
}
