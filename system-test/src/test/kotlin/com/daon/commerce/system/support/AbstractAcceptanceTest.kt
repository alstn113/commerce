package com.daon.commerce.system.support

import com.daon.commerce.system.support.acceptance.CartSteps
import com.daon.commerce.system.support.acceptance.CouponSteps
import com.daon.commerce.system.support.acceptance.NotificationSteps
import com.daon.commerce.system.support.acceptance.OrderSteps
import com.daon.commerce.system.support.acceptance.PaymentSteps
import com.daon.commerce.system.support.acceptance.ProductSteps
import com.daon.commerce.system.support.acceptance.SchedulerSteps

abstract class AbstractAcceptanceTest : AbstractApiTest() {
    val productSteps by lazy { ProductSteps(this) }
    val couponSteps by lazy { CouponSteps(this) }
    val cartSteps by lazy { CartSteps(this) }
    val orderSteps by lazy { OrderSteps(this) }
    val paymentSteps by lazy { PaymentSteps(this) }
    val schedulerSteps by lazy { SchedulerSteps(this) }
    val notificationSteps by lazy { NotificationSteps(this) }
}
