package com.commerce.system.contract

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.comparables.shouldBeGreaterThanOrEqualTo
import io.kotest.matchers.shouldBe
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import com.commerce.catalog.config.KafkaTopicConfig as CatalogTopicConfig
import com.commerce.coupon.config.KafkaTopicConfig as CouponTopicConfig
import com.commerce.notification.config.KafkaTopicConfig as NotificationTopicConfig
import com.commerce.order.config.KafkaTopicConfig as OrderTopicConfig

class KafkaTopicContractTest :
    DescribeSpec({
        val order = OrderTopicConfig()
        val coupon = CouponTopicConfig()
        val catalog = CatalogTopicConfig()
        val notification = NotificationTopicConfig()
        val declared = listOf(
            order.orderEventsTopic(),
            order.productEventsTopic(),
            order.usageCommandsTopic(),
            order.usageResultsDeadLetterTopic(),
            coupon.usageCommandsTopic(),
            coupon.usageCommandsDeadLetterTopic(),
            coupon.usageResultsTopic(),
            coupon.issueRequestsTopic(),
            coupon.issueRequestsDeadLetterTopic(),
            catalog.productEventsDeadLetterTopic(),
            catalog.orderEventsRankingDeadLetterTopic(),
            notification.orderEventsDeadLetterTopic(),
        )

        fun registered(type: Class<*>, vararg profiles: String): Boolean {
            val context = AnnotationConfigApplicationContext()
            context.environment.setActiveProfiles(*profiles)
            context.register(type)
            return context.containsBeanDefinition("kafkaTopicConfig")
        }

        describe("로컬·시험 토픽 선언") {
            it("서비스 넷이 선언한 토픽 12개 중 같은 토픽은 파티션 수가 같다") {
                declared.size shouldBe 12
                declared.groupBy { topic -> topic.name() }.values.forEach { sameName ->
                    sameName.map { topic -> topic.numPartitions() }.distinct().size shouldBe 1
                }
            }

            it("local과 test 프로필에서만 등록되고 그 밖에서는 앱이 토픽을 만들지 않는다") {
                listOf(
                    OrderTopicConfig::class.java,
                    CouponTopicConfig::class.java,
                    CatalogTopicConfig::class.java,
                    NotificationTopicConfig::class.java,
                ).forEach { type ->
                    registered(type, "local") shouldBe true
                    registered(type, "test") shouldBe true
                    registered(type, "prod") shouldBe false
                    registered(type) shouldBe false
                }
            }

            it("DLT 파티션 수는 원본 토픽 이상이다") {
                val partitions = declared.associate { topic -> topic.name() to topic.numPartitions() }
                val deadLetters = partitions.filterKeys { name -> name.endsWith(".DLT") }

                deadLetters.size shouldBe 6
                deadLetters.forEach { (name, count) ->
                    count shouldBeGreaterThanOrEqualTo partitions.getValue(sourceOf(name))
                }
            }
        }
    }) {
    companion object {
        private fun sourceOf(deadLetterName: String): String {
            return deadLetterName.removeSuffix(".DLT").removeSuffix(".catalog-ranking")
        }
    }
}
