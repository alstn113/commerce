package commerce.order.order.domain

/**
 * 주문 상태. 전이는 저장소의 조건부 변경으로만 일어나고(경쟁하면 한쪽만 성공), 이 표가 허용되는 전이입니다.
 *   PENDING → PAYING (confirm 직전, 만료 전일 때만)      PENDING → EXPIRED (만료 배치, 아직 PENDING일 때만)
 *   PAYING → PAID (승인) / PAYING → PENDING (카드 거절)    PAID → HOLD (쿠폰 확정 거절) → CANCELED (승인 취소)
 *   PAID → CANCELED (마지막 수량까지 취소)
 */
enum class OrderStatus { PENDING, PAYING, PAID, HOLD, CANCELED, EXPIRED }
