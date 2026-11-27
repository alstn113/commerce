package commerce.order.payment.infra.toss.dto

/** 정산 한 줄. 취소 거래는 amount·fees·payOutAmount가 음수(가정: 문서에서 부호를 확인 못 함). */
data class TossSettlement(val paymentKey: String, val orderId: String, val transactionKey: String, val amount: Long, val fees: Long, val payOutAmount: Long, val soldDate: java.time.LocalDate)
