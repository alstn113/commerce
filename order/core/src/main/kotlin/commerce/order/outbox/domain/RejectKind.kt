package commerce.order.outbox.domain

/** 계약상 거절 종류. UNPROCESSABLE(422)은 확정에서 "주문 서비스 버그 신호"입니다(51 §3·§4-3). */
enum class RejectKind { BAD_REQUEST, NOT_FOUND, CONFLICT, UNPROCESSABLE }
