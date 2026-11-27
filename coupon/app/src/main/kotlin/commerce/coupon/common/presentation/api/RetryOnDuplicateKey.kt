package commerce.coupon.common.presentation.api

import org.springframework.dao.DataIntegrityViolationException

/**
 * 같은 사용 건을 두 트랜잭션이 동시에 처음 만들면(예약과 묘비 해제) 한쪽이 UNIQUE에 걸려 통째로 롤백됩니다.
 * 트랜잭션 밖에서 한 번 다시 실행하면 이번에는 먼저 커밋된 행을 보고 그 기준으로 답합니다.
 */
fun <T> retryOnDuplicateKey(block: () -> T): T = try { block() } catch (e: DataIntegrityViolationException) { block() }
