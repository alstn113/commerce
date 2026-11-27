package commerce.order.acceptance

import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.system.support.AbstractAcceptanceTest
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/** 장바구니 → 주문 → 쿠폰 결제 → 취소 흐름. 각 줄이 HTTP 호출 하나 또는 배치 한 바퀴입니다. */
class CouponPaymentAcceptanceTest : AbstractAcceptanceTest() {
    private val 고객 = 1L

    @Test
    fun `쿠폰으로 결제하면 쿠폰이 사용되고 결제 완료 알림이 간다`() {
        val 노트북 = 상품.만든다(가격 = 20_000)
        val 쿠폰ID = 쿠폰.발급한다(쿠폰.정액_템플릿을_만든다(할인 = 3_000), 고객)

        장바구니.담는다(고객, 노트북, 1)
        val 주문ID = 주문.주문한다(고객)
        val 준비 = 결제.준비한다(주문ID, 고객, 쿠폰ID)
        준비.금액 shouldBe 17_000L
        쿠폰.상태(고객, 쿠폰ID) shouldBe "RESERVED"

        결제.승인한다(주문ID, 고객, 준비, 결제.결제창에서_인증한다(준비)).status shouldBe 200
        배치.쿠폰_명령을_보낸다()
        배치.사건을_보낸다()
        알림.받을_때까지_기다려_보낸다(주문ID, 개수 = 1)

        주문.상태(주문ID) shouldBe "PAID"
        쿠폰.상태(고객, 쿠폰ID) shouldBe "USED"
        알림.목록(고객).single()["message"] as String shouldContain "17000원"
    }

    @Test
    fun `카드가 거절되면 쿠폰이 풀리고 다른 카드로 다시 결제할 수 있다`() {
        val 노트북 = 상품.만든다(가격 = 20_000)
        val 쿠폰ID = 쿠폰.발급한다(쿠폰.정액_템플릿을_만든다(할인 = 3_000), 고객)
        장바구니.담는다(고객, 노트북, 1)
        val 주문ID = 주문.주문한다(고객)

        pg.inject(Fault.DECLINE)
        val 첫시도 = 결제.준비한다(주문ID, 고객, 쿠폰ID)
        결제.승인한다(주문ID, 고객, 첫시도, 결제.결제창에서_인증한다(첫시도)).status shouldBe 402
        배치.쿠폰_명령을_보낸다()
        쿠폰.상태(고객, 쿠폰ID) shouldBe "ISSUED"

        val 둘째시도 = 결제.준비한다(주문ID, 고객, 쿠폰ID)
        (둘째시도.시도ID == 첫시도.시도ID) shouldBe false
        결제.승인한다(주문ID, 고객, 둘째시도, 결제.결제창에서_인증한다(둘째시도)).status shouldBe 200
        배치.쿠폰_명령을_보낸다()
        쿠폰.상태(고객, 쿠폰ID) shouldBe "USED"
    }

    @Test
    fun `결제한 주문을 전체 취소하면 환불되고 쿠폰이 돌아온다`() {
        val 노트북 = 상품.만든다(가격 = 20_000, 재고 = 5)
        val 쿠폰ID = 쿠폰.발급한다(쿠폰.정액_템플릿을_만든다(할인 = 3_000), 고객)
        장바구니.담는다(고객, 노트북, 1)
        val 주문ID = 주문.주문한다(고객)
        val 준비 = 결제.준비한다(주문ID, 고객, 쿠폰ID)
        결제.승인한다(주문ID, 고객, 준비, 결제.결제창에서_인증한다(준비))
        배치.쿠폰_명령을_보낸다()

        주문.취소한다(주문ID, 고객) shouldBe 17_000L
        배치.쿠폰_명령을_보낸다()

        주문.상태(주문ID) shouldBe "CANCELED"
        쿠폰.상태(고객, 쿠폰ID) shouldBe "ISSUED"
        상품.재고(노트북) shouldBe 5
    }

    @Test
    fun `일부를 먼저 취소하면 쿠폰은 그대로이고 남은 수량까지 취소하면 그때 돌아온다`() {
        val 펜 = 상품.만든다(가격 = 10_000)
        val 쿠폰ID = 쿠폰.발급한다(쿠폰.정액_템플릿을_만든다(할인 = 3_000), 고객)
        장바구니.담는다(고객, 펜, 2)
        val 주문ID = 주문.주문한다(고객)
        val 준비 = 결제.준비한다(주문ID, 고객, 쿠폰ID)
        결제.승인한다(주문ID, 고객, 준비, 결제.결제창에서_인증한다(준비))
        배치.쿠폰_명령을_보낸다()
        val 품목 = 주문.품목ID들(주문ID).single()

        주문.취소한다(주문ID, 고객, 수량 = mapOf(품목 to 1)) shouldBe 8_500L
        배치.쿠폰_명령을_보낸다()
        쿠폰.상태(고객, 쿠폰ID) shouldBe "USED"

        주문.취소한다(주문ID, 고객) shouldBe 8_500L
        배치.쿠폰_명령을_보낸다()
        쿠폰.상태(고객, 쿠폰ID) shouldBe "ISSUED"
    }
}

/** 승인 응답을 잃은 결제가 웹훅으로 마무리되는 흐름. */
class PaymentUnknownAcceptanceTest : AbstractAcceptanceTest() {
    @Test
    fun `승인 응답을 잃어도 쿠폰은 예약된 채 기다리고 웹훅이 오면 결제와 쿠폰 확정이 끝난다`() {
        val 고객 = 1L
        val 노트북 = 상품.만든다(가격 = 20_000)
        val 쿠폰ID = 쿠폰.발급한다(쿠폰.정액_템플릿을_만든다(할인 = 3_000), 고객)
        장바구니.담는다(고객, 노트북, 1)
        val 주문ID = 주문.주문한다(고객)
        val 준비 = 결제.준비한다(주문ID, 고객, 쿠폰ID)

        pg.inject(Fault.TIMEOUT_AFTER_APPROVE)
        결제.승인한다(주문ID, 고객, 준비, 결제.결제창에서_인증한다(준비)).status shouldBe 202
        주문.상태(주문ID) shouldBe "PAYING"
        쿠폰.상태(고객, 쿠폰ID) shouldBe "RESERVED"

        repeat(2) { 결제.웹훅을_받는다(준비).status shouldBe 200 } // 재전송돼도 한 번만 반영
        배치.쿠폰_명령을_보낸다()
        배치.사건을_보낸다()
        알림.받을_때까지_기다려_보낸다(주문ID, 개수 = 1)

        주문.상태(주문ID) shouldBe "PAID"
        쿠폰.상태(고객, 쿠폰ID) shouldBe "USED"
        알림.목록(고객).map { it["type"] } shouldContainExactly listOf("ORDER_PAID")
    }
}
