package commerce.system.support

import commerce.order.application.*
import commerce.order.application.port.*
import commerce.order.application.dto.*
import commerce.order.application.exception.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.coupon.dto.*
import commerce.order.infra.toss.*
import commerce.order.infra.toss.dto.*
import commerce.order.infra.kafka.*
import commerce.order.presentation.api.*
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicReference

fun Instant.ts(): java.sql.Timestamp = java.sql.Timestamp.from(this)

/** 두 서비스가 함께 보는 시계. 테스트가 시간을 앞으로 돌립니다. */
object TestClock : Clock() {
    private val now = AtomicReference(Instant.parse("2026-11-26T03:00:00Z"))
    fun reset() = now.set(Instant.parse("2026-11-26T03:00:00Z"))
    fun advance(d: Duration) { now.updateAndGet { it.plus(d) } }
    override fun instant(): Instant = now.get()
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?) = this
}
