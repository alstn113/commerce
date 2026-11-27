package commerce.coupon.infra.persistence

import java.sql.Timestamp
import java.time.Instant

internal fun Instant.ts(): Timestamp = Timestamp.from(this)
