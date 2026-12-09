package com.commerce.coupon.firstcome.application

import java.util.concurrent.atomic.AtomicBoolean

class FirstComeRecoveryFaults {
    val loseNextKafkaAck = AtomicBoolean()
    val failNextCleanup = AtomicBoolean()
}
