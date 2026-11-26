package commerce.system.support

import commerce.system.support.acceptance.결제Steps
import commerce.system.support.acceptance.배치Steps
import commerce.system.support.acceptance.상품Steps
import commerce.system.support.acceptance.알림Steps
import commerce.system.support.acceptance.장바구니Steps
import commerce.system.support.acceptance.주문Steps
import commerce.system.support.acceptance.쿠폰Steps

/** 여러 API를 엮은 흐름(heymoa: 흐름 이름 + AcceptanceTest). 단계는 support/acceptance의 한글 Steps로 씁니다. */
abstract class AbstractAcceptanceTest : AbstractApiTest() {
    val 상품 by lazy { 상품Steps(this) }
    val 쿠폰 by lazy { 쿠폰Steps(this) }
    val 장바구니 by lazy { 장바구니Steps(this) }
    val 주문 by lazy { 주문Steps(this) }
    val 결제 by lazy { 결제Steps(this) }
    val 배치 by lazy { 배치Steps(this) }
    val 알림 by lazy { 알림Steps(this) }
}
