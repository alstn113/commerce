package commerce.coupon.firstcome.application.port

/**
 * 대기열(로드맵 3단계, 입장 제한). 줄 서기 → 입장 배치가 정해진 속도로 앞에서부터 입장권(유효 시간) → 입장권이 있어야 응모.
 * 실무: G마켓 Redcarpet(Redis Sorted Set 대기·진행), Cloudflare·Shopify 입장 제어. 재고·쿠폰은 세지 않고 들어오는 양만 조절합니다.
 */
interface WaitingRoom {
    sealed interface Position {
        data class Waiting(val rank: Long) : Position
        /** @param remainingMs 입장권이 남은 시간(Redis 시계 기준) */
        data class Admitted(val remainingMs: Long) : Position
        data object SoldOut : Position
        data object None : Position
        data object NoQueue : Position
        data object Recovering : Position // 일부 키 유실로 닫힘(평상시 NONE과 구분)
    }
    /** 줄 서기(이미 서 있으면 그 자리 그대로) */
    fun join(templateId: Long, userId: Long): Position
    fun position(templateId: Long, userId: Long): Position
    /** 이번 1초에 아직 안 했으면 앞에서부터 최대 n명 입장(이벤트 전체에서 1초에 한 번, 서버가 여러 대여도). @return 입장시킨 수 */
    fun admit(templateId: Long, n: Int, passFor: java.time.Duration): Int
}
