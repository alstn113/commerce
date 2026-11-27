package commerce.order.common.infra.persistence

import com.querydsl.jpa.impl.JPAUpdateClause
import jakarta.persistence.EntityManager

internal fun EntityManager.executeFresh(update: JPAUpdateClause): Long {
    flush()
    val updated = update.execute()
    clear()
    return updated
}

internal fun EntityManager.forgetCached() {
    flush()
    clear()
}
