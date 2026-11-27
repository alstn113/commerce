package com.daon.commerce.system.support.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest

class SchedulerSteps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun relayCouponCommands() {
        acceptanceTest.relayAll()
    }

    fun relayOrderEvents() {
        repeat(EVENT_RELAY_ROUNDS) {
            if (acceptanceTest.relayOrderEventsService() == 0) {
                return
            }
        }
        error("사건 outbox를 ${EVENT_RELAY_ROUNDS}바퀴 안에 비우지 못함")
    }

    companion object {
        private const val EVENT_RELAY_ROUNDS = 20
    }
}
