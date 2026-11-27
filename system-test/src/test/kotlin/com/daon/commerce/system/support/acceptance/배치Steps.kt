package com.daon.commerce.system.support.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest

class 배치Steps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun 쿠폰_명령을_보낸다() {
        acceptanceTest.relayAll()
    }

    fun 사건을_보낸다() {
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
