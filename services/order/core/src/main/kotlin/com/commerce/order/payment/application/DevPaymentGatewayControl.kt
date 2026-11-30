package com.commerce.order.payment.application

// 왜: local·test의 /dev 엔드포인트가 가짜 PG를 조종하는 통로라서 presentation이 infra 클래스를 직접 참조하지 않게 둠
interface DevPaymentGatewayControl {
    fun authenticate(orderId: String, amount: Long): String

    fun injectDevFault(fault: String): Int

    fun pendingDevFaults(): Int

    fun canceledAmount(orderId: String): Long

    fun confirmCallCount(): Int
}
