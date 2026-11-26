package commerce.system.support.acceptance

import commerce.system.support.AbstractAcceptanceTest
import commerce.system.support.Env
import commerce.system.support.Res
import io.kotest.matchers.shouldBe

// 인수 테스트의 단계. ~를_만든다 = 직접 저장(전제), ~한다 = HTTP 호출(검증 대상).

class 상품Steps(private val t: AbstractAcceptanceTest) {
    fun 만든다(가격: Long, 재고: Int = 100): Long = t.createProduct("상품$가격", 가격, 재고)
    fun 재고(상품ID: Long) = t.stock(상품ID)
}

class 쿠폰Steps(private val t: AbstractAcceptanceTest) {
    fun 정액_템플릿을_만든다(할인: Long, 최소주문: Long = 0, 유효일: Int = 30): Long = t.template(value = 할인, min = 최소주문, validDays = 유효일)

    fun 발급한다(템플릿ID: Long, 사용자: Long): Long {
        val r = t.couponApi.post("/coupon-templates/$템플릿ID/issue", mapOf("userId" to 사용자))
        r.status shouldBe 200
        return (r.map["userCouponId"] as Number).toLong()
    }

    fun 상태(사용자: Long, 쿠폰ID: Long): String {
        @Suppress("UNCHECKED_CAST")
        val list = t.couponApi.get("/users/$사용자/coupons").body as List<Map<String, Any?>>
        return list.single { (it["userCouponId"] as Number).toLong() == 쿠폰ID }["status"] as String
    }
}

class 장바구니Steps(private val t: AbstractAcceptanceTest) {
    fun 담는다(사용자: Long, 상품ID: Long, 수량: Int) {
        t.orderApi.post("/users/$사용자/cart/items/$상품ID", mapOf("quantity" to 수량)).status shouldBe 200
    }
}

class 주문Steps(private val t: AbstractAcceptanceTest) {
    fun 주문한다(사용자: Long): Long {
        val r = t.orderApi.post("/users/$사용자/orders")
        r.status shouldBe 200
        return (r.map["orderId"] as Number).toLong()
    }

    fun 조회한다(주문ID: Long): Map<String, Any?> = t.orderApi.get("/orders/$주문ID").map
    fun 상태(주문ID: Long) = 조회한다(주문ID)["status"]

    fun 취소한다(주문ID: Long, 사용자: Long, 수량: Map<Long, Int>? = null, 귀책: String = "CUSTOMER"): Long {
        val r = t.orderApi.post("/orders/$주문ID/cancel", mapOf("userId" to 사용자, "fault" to 귀책, "quantities" to 수량))
        r.status shouldBe 200
        return (r.map["refund"] as Number).toLong()
    }

    @Suppress("UNCHECKED_CAST")
    fun 품목ID들(주문ID: Long) = (조회한다(주문ID)["units"] as List<Map<String, Any?>>).map { (it["itemId"] as Number).toLong() }.distinct()
}

data class 결제준비(val 시도ID: String, val 금액: Long)

class 결제Steps(private val t: AbstractAcceptanceTest) {
    fun 준비한다(주문ID: Long, 사용자: Long, 쿠폰ID: Long? = null): 결제준비 {
        val r = t.orderApi.post("/orders/$주문ID/payments/prepare", mapOf("userId" to 사용자, "userCouponId" to 쿠폰ID))
        r.status shouldBe 200
        return 결제준비(r.map["attemptId"] as String, (r.map["amount"] as Number).toLong())
    }

    /** 브라우저의 토스 결제창 대신 가짜 토스에서 인증(전제) */
    fun 결제창에서_인증한다(준비: 결제준비): String = t.pg.authenticate(준비.시도ID, 준비.금액)

    fun 승인한다(주문ID: Long, 사용자: Long, 준비: 결제준비, paymentKey: String): Res =
        t.orderApi.post("/orders/$주문ID/payments/confirm",
            mapOf("userId" to 사용자, "paymentKey" to paymentKey, "paymentAttemptId" to 준비.시도ID, "amount" to 준비.금액))

    fun 웹훅을_받는다(준비: 결제준비): Res =
        t.orderApi.post("/webhooks/toss", mapOf("eventType" to "PAYMENT_STATUS_CHANGED", "data" to mapOf("orderId" to 준비.시도ID, "status" to "DONE")))
}

/** 스케줄러가 하는 일을 테스트가 직접 한 바퀴 돌립니다(heymoa의 드레인 확장과 같은 자리). */
class 배치Steps(private val t: AbstractAcceptanceTest) {
    fun 쿠폰_명령을_보낸다() = t.relayAll()
    fun 사건을_보낸다() {
        repeat(20) { if (t.relayOrderEvents() == 0) return }
        error("사건 outbox를 20바퀴 안에 비우지 못함")
    }
}

class 알림Steps(private val t: AbstractAcceptanceTest) {
    @Suppress("UNCHECKED_CAST")
    fun 목록(사용자: Long) = t.notificationApi.get("/users/$사용자/notifications").body as List<Map<String, Any?>>

    /** 사건이 Kafka를 거쳐 알림 서비스에 닿을 때까지 기다렸다가 발송까지 */
    fun 받을_때까지_기다려_보낸다(주문ID: Long, 개수: Int) {
        t.eventually { t.inbox(주문ID).size shouldBe 개수 }
        t.dispatcher() shouldBe 개수
    }
}

