package commerce.coupon.issue.application

import commerce.order.cancel.application.*
import commerce.order.cancel.domain.*
import commerce.order.cart.application.*
import commerce.order.order.application.*
import commerce.order.order.domain.*
import commerce.order.outbox.application.*
import commerce.order.outbox.domain.*
import commerce.order.outbox.infra.coupon.*
import commerce.order.payment.application.*
import commerce.order.payment.domain.*
import commerce.order.payment.infra.toss.*
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.order.product.application.*
import commerce.order.reconciliation.application.*
import commerce.order.reconciliation.domain.*
import commerce.system.support.*
import commerce.system.support.FaultyCouponHttp.Mode
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.junit.jupiter.api.Test
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import java.sql.DriverManager
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 선착순 발급(49): 통계 행 잠금 아래 잔량·1인 1장 판정. */
class IssueCouponServiceIT : AbstractIntegrationTest() {

    @Test
    fun `마지막 한 장에 10명이 몰리면 한 장만 발급한다`() {
        val t = template(maxIssue = 1)
        val codes = concurrently(10) { i -> issue(t, 100L + i).let { if (it.ok) "OK" else it.body["code"] } }
        codes shouldContainExactlyInAnyOrder listOf("OK") + List(9) { "SOLD_OUT" }
        Env.couponDb.sql("SELECT COUNT(*) FROM user_coupons").query(Int::class.java).single() shouldBe 1
    }

    @Test
    fun `같은 사람이 동시에 10번 요청해도 한 장만 발급하고 나머지에는 기존 쿠폰 ID를 준다`() {
        val t = template()
        val res = concurrently(10) { issue(t, 1) }
        res.count { it.ok } shouldBe 1
        val id = res.first { it.ok }.body["userCouponId"]
        res.filter { !it.ok }.map { it.body["userCouponId"] }.toSet() shouldBe setOf(id)
    }

    @Test
    fun `발급은 통계 행 잠금 뒤에 실제로 줄을 서고 잠금이 풀린 뒤 최신 값으로 판정한다`() {
        val t = template(maxIssue = 1)
        DriverManager.getConnection(Env.url("coupon_db"), "root", "root").use { holder ->
            holder.autoCommit = false
            // 다른 사람이 마지막 한 장을 발급하는 중이라고 치고, 통계 행을 잡은 채 커밋하지 않습니다.
            holder.createStatement().executeQuery("SELECT issue_count FROM coupon_template_stats WHERE template_id = $t FOR UPDATE").close()

            val issuing = CompletableFuture.supplyAsync { issue(t, 1) }
            eventually(10_000) { lockWaiters("coupon_template_stats") shouldBeGreaterThan 0 }
            Thread.sleep(300)
            issuing.isDone shouldBe false // 잠금을 쥐고 있는 동안은 판정이 나지 않음

            // 앞사람이 마지막 장을 가져가고 커밋
            holder.createStatement().executeUpdate("UPDATE coupon_template_stats SET issue_count = 1 WHERE template_id = $t")
            holder.commit()

            val res = issuing.get(10, TimeUnit.SECONDS)
            res.body["code"] shouldBe "SOLD_OUT" // 잠금을 얻은 뒤 최신 값(1)으로 판정
        }
    }

    @Test
    fun `매진된 템플릿은 통계 행 잠금을 기다리지 않고 바로 SOLD_OUT을 준다`() {
        val t = template(maxIssue = 1)
        issue(t, 1).ok shouldBe true
        DriverManager.getConnection(Env.url("coupon_db"), "root", "root").use { holder ->
            holder.autoCommit = false
            holder.createStatement().executeQuery("SELECT issue_count FROM coupon_template_stats WHERE template_id = $t FOR UPDATE").close()
            // 누가 통계 행을 쥐고 있어도 매진 판정은 잠금 없이 끝납니다
            CompletableFuture.supplyAsync { issue(t, 2) }.get(3, TimeUnit.SECONDS).body["code"] shouldBe "SOLD_OUT"
            holder.rollback()
        }
    }
}
