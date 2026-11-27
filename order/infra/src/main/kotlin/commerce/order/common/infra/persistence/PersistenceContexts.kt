package commerce.order.common.infra.persistence

import com.querydsl.jpa.impl.JPAUpdateClause
import jakarta.persistence.EntityManager

/** 조건부 UPDATE: 미뤄 둔 쓰기를 먼저 보내고, 끝나면 1차 캐시의 낡은 값을 버립니다. */
internal fun EntityManager.executeFresh(update: JPAUpdateClause): Long {
    flush()
    val updated = update.execute()
    clear()
    return updated
}

/** 잠금 읽기 전에 1차 캐시를 비웁니다: 앞서 잠금 없이 읽은 엔티티가 잠금 읽기 결과로 낡은 채 돌아오지 않게. */
internal fun EntityManager.forgetCached() {
    flush()
    clear()
}
