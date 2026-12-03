package com.commerce.order.payment.infra.tosspayments

import com.commerce.order.payment.application.DevPaymentGatewayControl

class FakeTossControlClient(baseUrl: String, secretKey: String) : DevPaymentGatewayControl {
    private val restClient = RestTossPaymentsClient.httpClient(baseUrl, secretKey)

    override fun authenticate(orderId: String, amount: Long): String {
        return checkNotNull(
            restClient
                .post()
                .uri("/dev/authenticate")
                .body(mapOf("orderId" to orderId, "amount" to amount))
                .retrieve()
                .body(Key::class.java),
        ).paymentKey
    }

    override fun injectDevFault(fault: String): Int {
        return checkNotNull(
            restClient
                .post()
                .uri("/dev/faults")
                .body(mapOf("fault" to fault))
                .retrieve()
                .body(Int::class.java),
        )
    }

    override fun pendingDevFaults(): Int {
        return checkNotNull(
            restClient
                .get()
                .uri("/dev/faults")
                .retrieve()
                .body(Int::class.java),
        )
    }

    override fun canceledAmount(orderId: String): Long {
        return checkNotNull(
            restClient
                .get()
                .uri("/dev/canceled/{orderId}", orderId)
                .retrieve()
                .body(Long::class.java),
        )
    }

    override fun confirmCallCount(): Int {
        return checkNotNull(
            restClient
                .get()
                .uri("/dev/confirm-count")
                .retrieve()
                .body(Int::class.java),
        )
    }

    private data class Key(val paymentKey: String)
}
