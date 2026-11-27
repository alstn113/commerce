package commerce.order.payment.infra.toss

class TossApiException(
    val httpStatus: Int,
    val code: String,
) : RuntimeException("$httpStatus $code")
