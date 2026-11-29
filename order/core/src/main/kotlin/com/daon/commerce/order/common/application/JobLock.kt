package com.daon.commerce.order.common.application

interface JobLock {
    fun runAlone(name: String, block: () -> Unit): Boolean
}
