package com.commerce.order.config

import com.commerce.order.cancel.presentation.scheduler.CancelHeldOrdersScheduler
import com.commerce.order.ordering.presentation.scheduler.ExpireUnpaidOrdersScheduler
import com.commerce.order.outbox.presentation.scheduler.RelayOrderEventsScheduler
import com.commerce.order.payment.presentation.scheduler.RelayCouponCommandsScheduler
import com.commerce.order.product.presentation.scheduler.RelayProductEventsScheduler
import com.commerce.order.reconciliation.presentation.scheduler.ReconcileExpiredOrderPaymentsScheduler
import com.commerce.order.reconciliation.presentation.scheduler.ReconcilePaymentsScheduler
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import org.springframework.scheduling.annotation.Scheduled
import java.time.Duration

class JobScheduleSettingsTest :
    DescribeSpec({
        val required = mapOf(
            "commerce.coupon-base-url" to "http://coupon",
            "commerce.pay-limit" to "15m",
            "commerce.paying-reconcile-after" to "90s",
            "commerce.unknown-reconcile-after" to "1m",
            "commerce.manual-review-after" to "30m",
            "commerce.internal-service-token" to "token",
        )
        val jobSchedulers = listOf(
            CancelHeldOrdersScheduler::class.java,
            ExpireUnpaidOrdersScheduler::class.java,
            ReconcilePaymentsScheduler::class.java,
            ReconcileExpiredOrderPaymentsScheduler::class.java,
        )

        fun propertiesOf(overrides: Map<String, String>): CommerceProperties {
            return Binder(MapConfigurationPropertySource(required + overrides))
                .bind("commerce", CommerceProperties::class.java)
                .get()
        }

        fun environmentOf(overrides: Map<String, String>): StandardEnvironment {
            return StandardEnvironment().apply {
                propertySources.addFirst(MapPropertySource("test", overrides))
            }
        }

        fun intervalOf(scheduler: Class<*>, environment: StandardEnvironment): Duration {
            val scheduled = scheduler.getMethod("run").getAnnotation(Scheduled::class.java)
            return Duration.parse(environment.resolvePlaceholders(scheduled.fixedDelayString))
        }

        fun lockAtLeastOf(scheduler: Class<*>, environment: StandardEnvironment): Duration {
            val lock = scheduler.getMethod("run").getAnnotation(SchedulerLock::class.java)
            return Duration.parse(environment.resolvePlaceholders(lock.lockAtLeastFor))
        }

        describe("릴레이 임대와 배치 주기 설정") {
            it("진행 중 승인과 결과 불명의 복구 대기 시간을 따로 바꾼다") {
                val settings = propertiesOf(mapOf("commerce.unknown-reconcile-after" to "2s"))
                settings.payingReconcileAfter shouldBe Duration.ofSeconds(90)
                settings.unknownReconcileAfter shouldBe Duration.ofSeconds(2)
            }

            it("주문 이벤트 복구 조회 주기는 기본 2초이고 독립적으로 바꿀 수 있다") {
                val scheduler = RelayOrderEventsScheduler::class.java
                intervalOf(scheduler, environmentOf(emptyMap())) shouldBe Duration.ofSeconds(2)
                val environment = environmentOf(mapOf("commerce.order-events-poll-delay" to "PT5S"))
                intervalOf(scheduler, environment) shouldBe Duration.ofSeconds(5)
            }

            it("상품 이벤트는 기본 5초, 쿠폰 명령은 기본 2초이고 각각 설정할 수 있다") {
                val defaults = environmentOf(emptyMap())
                intervalOf(RelayProductEventsScheduler::class.java, defaults) shouldBe Duration.ofSeconds(5)
                intervalOf(RelayCouponCommandsScheduler::class.java, defaults) shouldBe Duration.ofSeconds(2)

                val overrides = environmentOf(
                    mapOf(
                        "commerce.product-events-poll-delay" to "PT7S",
                        "commerce.coupon-commands-poll-delay" to "PT3S",
                    ),
                )
                intervalOf(RelayProductEventsScheduler::class.java, overrides) shouldBe Duration.ofSeconds(7)
                intervalOf(RelayCouponCommandsScheduler::class.java, overrides) shouldBe Duration.ofSeconds(3)
            }

            it("값을 주지 않으면 릴레이 임대는 운영 값(30초)이다") {
                propertiesOf(emptyMap()).relayLease shouldBe Duration.ofSeconds(30)
            }

            it("commerce 아래 relay-lease 키로 릴레이 임대를 바꾼다") {
                propertiesOf(mapOf("commerce.relay-lease" to "3s")).relayLease shouldBe Duration.ofSeconds(3)
            }

            it("만료·재조회·보류 취소 배치는 키가 없으면 운영 값(주기 10초, 최소 보유 5초)으로 돈다") {
                jobSchedulers.forEach { scheduler ->
                    intervalOf(scheduler, environmentOf(emptyMap())) shouldBe Duration.ofSeconds(10)
                    lockAtLeastOf(scheduler, environmentOf(emptyMap())) shouldBe Duration.ofSeconds(5)
                }
            }

            it("만료·재조회·보류 취소 배치는 같은 키로 주기와 최소 보유를 읽는다") {
                val environment = environmentOf(
                    mapOf(
                        "commerce.job-interval" to "PT1S",
                        "commerce.job-lock-at-least" to "PT0.5S",
                    ),
                )

                jobSchedulers.forEach { scheduler ->
                    intervalOf(scheduler, environment) shouldBe Duration.ofSeconds(1)
                    lockAtLeastOf(scheduler, environment) shouldBe Duration.ofMillis(500)
                }
            }
        }
    })
