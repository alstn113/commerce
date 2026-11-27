package com.daon.commerce.order.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest
import com.daon.commerce.system.support.FaultyTossPayments.Fault
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PaymentUnknownAcceptanceTest : AbstractAcceptanceTest() {
    @Test
    fun `승인 응답을 잃어도 쿠폰은 예약된 채 기다리고 웹훅이 오면 결제와 쿠폰 확정이 끝난다`() {
        val 고객 = 1L
        val 노트북 = 상품.만든다(가격 = 20_000)
        val 쿠폰ID = 쿠폰.발급한다(
            템플릿ID = 쿠폰.정액_템플릿을_만든다(할인 = 3_000),
            사용자 = 고객,
        )
        장바구니.담는다(
            사용자 = 고객,
            상품ID = 노트북,
            수량 = 1,
        )
        val 주문ID = 주문.주문한다(고객)
        val 준비 = 결제.준비한다(
            주문ID = 주문ID,
            사용자 = 고객,
            쿠폰ID = 쿠폰ID,
        )

        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        결제.승인한다(
            주문ID = 주문ID,
            사용자 = 고객,
            준비 = 준비,
            paymentKey = 결제.결제창에서_인증한다(준비),
        ).status shouldBe 202
        주문.상태(주문ID) shouldBe "PAYING"
        쿠폰.상태(
            사용자 = 고객,
            쿠폰ID = 쿠폰ID,
        ) shouldBe "RESERVED"

        repeat(2) {
            결제.웹훅을_받는다(준비).status shouldBe 200
        }
        배치.쿠폰_명령을_보낸다()
        배치.사건을_보낸다()
        알림.받을_때까지_기다려_보낸다(주문ID, 개수 = 1)

        주문.상태(주문ID) shouldBe "PAID"
        쿠폰.상태(
            사용자 = 고객,
            쿠폰ID = 쿠폰ID,
        ) shouldBe "USED"
        알림.목록(고객).map { 받은알림 -> 받은알림["type"] } shouldContainExactly listOf("ORDER_PAID")
    }
}
