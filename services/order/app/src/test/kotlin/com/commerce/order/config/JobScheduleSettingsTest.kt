package com.commerce.order.config

import com.commerce.order.cancel.presentation.scheduler.CancelHeldOrdersScheduler
import com.commerce.order.ordering.presentation.scheduler.ExpireUnpaidOrdersScheduler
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
            "commerce.reconcile-after" to "1m",
            "commerce.manual-review-after" to "30m",
            "commerce.jobs-enabled" to "true",
            "commerce.internal-service-token" to "token",
        )
        val jobSchedulers = listOf(
            CancelHeldOrdersScheduler::class.java,
            ExpireUnpaidOrdersScheduler::class.java,
            ReconcilePaymentsScheduler::class.java,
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
            it("값을 주지 않으면 운영 값(임대 30초, 주기 10초, 최소 보유 5초)이다") {
                val properties = propertiesOf(emptyMap())

                properties.relayLease shouldBe Duration.ofSeconds(30)
                properties.jobInterval shouldBe Duration.ofSeconds(10)
                properties.jobLockAtLeast shouldBe Duration.ofSeconds(5)
            }

            it("commerce 아래 relay-lease·job-interval·job-lock-at-least 키로 바꾼다") {
                val properties = propertiesOf(
                    mapOf(
                        "commerce.relay-lease" to "3s",
                        "commerce.job-interval" to "1s",
                        "commerce.job-lock-at-least" to "500ms",
                    ),
                )

                properties.relayLease shouldBe Duration.ofSeconds(3)
                properties.jobInterval shouldBe Duration.ofSeconds(1)
                properties.jobLockAtLeast shouldBe Duration.ofMillis(500)
            }

            it("만료·재조회·보류 취소 배치는 키가 없으면 Properties 기본값과 같은 주기와 최소 보유로 돈다") {
                val properties = propertiesOf(emptyMap())

                jobSchedulers.forEach { scheduler ->
                    intervalOf(scheduler, environmentOf(emptyMap())) shouldBe properties.jobInterval
                    lockAtLeastOf(scheduler, environmentOf(emptyMap())) shouldBe properties.jobLockAtLeast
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
