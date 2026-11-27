package com.daon.commerce.system.support

import com.daon.commerce.system.support.acceptance.결제Steps
import com.daon.commerce.system.support.acceptance.배치Steps
import com.daon.commerce.system.support.acceptance.상품Steps
import com.daon.commerce.system.support.acceptance.알림Steps
import com.daon.commerce.system.support.acceptance.장바구니Steps
import com.daon.commerce.system.support.acceptance.주문Steps
import com.daon.commerce.system.support.acceptance.쿠폰Steps

@Suppress("ktlint:standard:property-naming")
abstract class AbstractAcceptanceTest : AbstractApiTest() {
    val 상품 by lazy { 상품Steps(this) }
    val 쿠폰 by lazy { 쿠폰Steps(this) }
    val 장바구니 by lazy { 장바구니Steps(this) }
    val 주문 by lazy { 주문Steps(this) }
    val 결제 by lazy { 결제Steps(this) }
    val 배치 by lazy { 배치Steps(this) }
    val 알림 by lazy { 알림Steps(this) }
}
