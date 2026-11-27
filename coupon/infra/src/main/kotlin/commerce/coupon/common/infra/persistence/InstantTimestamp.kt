package commerce.coupon.common.infra.persistence

import java.sql.Timestamp
import java.time.Instant

internal fun Instant.ts(): Timestamp = Timestamp.from(this)
