package com.commerce.order.payment.infra.tosspayments

import com.commerce.order.payment.infra.tosspayments.dto.PaymentLookupResponse
import com.commerce.order.payment.infra.tosspayments.dto.SettlementResponse
import com.commerce.order.payment.infra.tosspayments.dto.TransactionResponse
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import java.net.http.HttpClient
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class RestTossPaymentsClient(baseUrl: String, secretKey: String) : TossPaymentsClient {
    private val restClient = httpClient(baseUrl, secretKey)
    private val lookupClient = httpClient(baseUrl, secretKey, Duration.ofSeconds(5))

    override fun confirm(
        paymentKey: String,
        orderId: String,
        amount: Long,
        idempotencyKey: String,
    ): PaymentLookupResponse {
        return restClient
            .post()
            .uri("/v1/payments/confirm")
            .header("Idempotency-Key", idempotencyKey)
            .body(mapOf("paymentKey" to paymentKey, "orderId" to orderId, "amount" to amount))
            .read(PaymentLookupResponse::class.java)
    }

    override fun cancel(
        paymentKey: String,
        cancelReason: String,
        cancelAmount: Long,
        idempotencyKey: String,
    ): PaymentLookupResponse {
        return restClient
            .post()
            .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
            .header("Idempotency-Key", idempotencyKey)
            .body(mapOf("cancelReason" to cancelReason, "cancelAmount" to cancelAmount))
            .read(PaymentLookupResponse::class.java)
    }

    override fun getByOrderId(orderId: String): PaymentLookupResponse? {
        return lookup("/v1/payments/orders/{orderId}", orderId)
    }

    override fun getByPaymentKey(paymentKey: String): PaymentLookupResponse? {
        return lookup("/v1/payments/{paymentKey}", paymentKey)
    }

    private fun lookup(path: String, key: String): PaymentLookupResponse? {
        try {
            return lookupClient.get().uri(path, key).read(PaymentLookupResponse::class.java)
        } catch (exception: TossPaymentsApiException) {
            if (exception.httpStatus == 404 && exception.code == "NOT_FOUND_PAYMENT") {
                return null
            }
            throw exception
        }
    }

    override fun transactions(from: Instant, to: Instant): List<TransactionResponse> {
        val queryEnd = if (to.nano > 0) to.plusSeconds(1) else to
        val transactions = mutableListOf<TransactionResponse>()
        val cursors = mutableSetOf<String>()
        var after: String? = null
        do {
            val page = restClient
                .get()
                .uri { builder ->
                    builder
                        .path("/v1/transactions")
                        .queryParam("startDate", KOREAN_DATETIME.format(from))
                        .queryParam("endDate", KOREAN_DATETIME.format(queryEnd))
                        .queryParam("limit", PAGE_SIZE)
                    after?.let { builder.queryParam("startingAfter", it) }
                    builder.build()
                }.read(Array<TransactionResponse>::class.java)
            transactions += page.filter { it.transactionAt >= from && it.transactionAt < to }
            after = page.lastOrNull()?.transactionKey
            check(after == null || cursors.add(after)) { "거래 조회 커서가 반복되었습니다." }
        } while (page.size == PAGE_SIZE)
        return transactions
    }

    override fun settlements(soldDate: LocalDate): List<SettlementResponse> {
        val settlements = mutableListOf<SettlementResponse>()
        var pageNumber = 1
        do {
            val page = restClient
                .get()
                .uri { builder ->
                    builder
                        .path("/v1/settlements")
                        .queryParam("startDate", soldDate)
                        .queryParam("endDate", soldDate.plusDays(1))
                        .queryParam("dateType", "soldDate")
                        .queryParam("page", pageNumber)
                        .queryParam("size", PAGE_SIZE)
                        .build()
                }.read(Array<Settlement>::class.java)
            settlements += page.filter { it.soldDate == soldDate }.map { it.toResponse() }
            pageNumber++
        } while (page.size == PAGE_SIZE)
        return settlements
    }

    private fun <T : Any> RestClient.RequestHeadersSpec<*>.read(type: Class<T>): T {
        try {
            return retrieve().body(type) ?: throw TossPaymentsApiException(502, "EMPTY_RESPONSE")
        } catch (exception: RestClientResponseException) {
            val code = try {
                exception.getResponseBodyAs(ErrorBody::class.java)?.code
            } catch (ignored: RestClientException) {
                null
            }
            throw TossPaymentsApiException(exception.statusCode.value(), code ?: "UNKNOWN_ERROR")
        } catch (ignored: RestClientException) {
            throw PgTimeoutException()
        }
    }

    private data class ErrorBody(val code: String?)

    private data class Fee(val fee: Long)

    private data class Settlement(
        val paymentKey: String,
        val orderId: String,
        val transactionKey: String,
        val amount: Long,
        val fees: List<Fee>,
        val payOutAmount: Long,
        val soldDate: LocalDate,
    ) {
        fun toResponse(): SettlementResponse {
            return SettlementResponse(
                paymentKey = paymentKey,
                orderId = orderId,
                transactionKey = transactionKey,
                amount = amount,
                fees = fees.sumOf { it.fee },
                payOutAmount = payOutAmount,
                soldDate = soldDate,
            )
        }
    }

    companion object {
        private const val PAGE_SIZE = 100
        private val KOREAN_DATETIME = DateTimeFormatter
            .ofPattern("yyyy-MM-dd'T'HH:mm:ss")
            .withZone(ZoneId.of("Asia/Seoul"))

        internal fun httpClient(
            baseUrl: String,
            secretKey: String,
            readTimeout: Duration = Duration.ofSeconds(60),
        ): RestClient {
            val client = HttpClient
                .newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build()
            return RestClient
                .builder()
                .baseUrl(baseUrl)
                .defaultHeaders { it.setBasicAuth(secretKey, "") }
                .requestFactory(JdkClientHttpRequestFactory(client).apply { setReadTimeout(readTimeout) })
                .build()
        }
    }
}
