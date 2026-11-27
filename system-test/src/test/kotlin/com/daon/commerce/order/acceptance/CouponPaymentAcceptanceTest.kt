package com.daon.commerce.order.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest
import com.daon.commerce.system.support.FaultyTossPayments.Fault
import com.daon.commerce.system.support.HttpResult
import com.daon.commerce.system.support.acceptance.결제준비
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class CouponPaymentAcceptanceTest : AbstractAcceptanceTest() {
    private val 고객 = 1L

    @Test
    fun `쿠폰으로 결제하면 쿠폰이 사용되고 결제 완료 알림이 간다`() {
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
        준비.금액 shouldBe 17_000L
        쿠폰상태(쿠폰ID) shouldBe "RESERVED"

        승인한다(주문ID, 준비).status shouldBe 200
        배치.쿠폰_명령을_보낸다()
        배치.사건을_보낸다()
        알림.받을_때까지_기다려_보낸다(주문ID, 개수 = 1)

        주문.상태(주문ID) shouldBe "PAID"
        쿠폰상태(쿠폰ID) shouldBe "USED"
        알림.목록(고객).single()["message"] as String shouldContain "17000원"
    }

    @Test
    fun `카드가 거절되면 쿠폰이 풀리고 다른 카드로 다시 결제할 수 있다`() {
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

        fakeTossPayments.inject(Fault.DECLINE)
        val 첫시도 = 결제.준비한다(
            주문ID = 주문ID,
            사용자 = 고객,
            쿠폰ID = 쿠폰ID,
        )
        승인한다(주문ID, 첫시도).status shouldBe 402
        배치.쿠폰_명령을_보낸다()
        쿠폰상태(쿠폰ID) shouldBe "ISSUED"

        val 둘째시도 = 결제.준비한다(
            주문ID = 주문ID,
            사용자 = 고객,
            쿠폰ID = 쿠폰ID,
        )
        (둘째시도.시도ID == 첫시도.시도ID) shouldBe false
        승인한다(주문ID, 둘째시도).status shouldBe 200
        배치.쿠폰_명령을_보낸다()
        쿠폰상태(쿠폰ID) shouldBe "USED"
    }

    @Test
    fun `결제한 주문을 전체 취소하면 환불되고 쿠폰이 돌아온다`() {
        val 노트북 = 상품.만든다(가격 = 20_000, 재고 = 5)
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
        승인한다(주문ID, 준비)
        배치.쿠폰_명령을_보낸다()

        주문.취소한다(
            주문ID = 주문ID,
            사용자 = 고객,
        ) shouldBe 17_000L
        배치.쿠폰_명령을_보낸다()

        주문.상태(주문ID) shouldBe "CANCELED"
        쿠폰상태(쿠폰ID) shouldBe "ISSUED"
        상품.재고(노트북) shouldBe 5
    }

    @Test
    fun `일부를 먼저 취소하면 쿠폰은 그대로이고 남은 수량까지 취소하면 그때 돌아온다`() {
        val 펜 = 상품.만든다(가격 = 10_000)
        val 쿠폰ID = 쿠폰.발급한다(
            템플릿ID = 쿠폰.정액_템플릿을_만든다(할인 = 3_000),
            사용자 = 고객,
        )
        장바구니.담는다(
            사용자 = 고객,
            상품ID = 펜,
            수량 = 2,
        )
        val 주문ID = 주문.주문한다(고객)
        val 준비 = 결제.준비한다(
            주문ID = 주문ID,
            사용자 = 고객,
            쿠폰ID = 쿠폰ID,
        )
        승인한다(주문ID, 준비)
        배치.쿠폰_명령을_보낸다()
        val 품목 = 주문.품목ID들(주문ID).single()

        주문.취소한다(
            주문ID = 주문ID,
            사용자 = 고객,
            수량 = mapOf(품목 to 1),
        ) shouldBe 8_500L
        배치.쿠폰_명령을_보낸다()
        쿠폰상태(쿠폰ID) shouldBe "USED"

        주문.취소한다(
            주문ID = 주문ID,
            사용자 = 고객,
        ) shouldBe 8_500L
        배치.쿠폰_명령을_보낸다()
        쿠폰상태(쿠폰ID) shouldBe "ISSUED"
    }

    private fun 쿠폰상태(쿠폰ID: Long): String {
        return 쿠폰.상태(
            사용자 = 고객,
            쿠폰ID = 쿠폰ID,
        )
    }

    private fun 승인한다(
        주문ID: Long,
        준비: 결제준비,
    ): HttpResult {
        return 결제.승인한다(
            주문ID = 주문ID,
            사용자 = 고객,
            준비 = 준비,
            paymentKey = 결제.결제창에서_인증한다(준비),
        )
    }
}
