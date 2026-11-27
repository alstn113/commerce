package com.daon.commerce.order.outbox.infra

import com.daon.commerce.coupon.usage.presentation.consumer.UsageCommandListener
import com.daon.commerce.order.payment.presentation.consumer.CouponReplyListener
import com.daon.commerce.system.support.MessageSignature
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.kafka.annotation.KafkaListener
import com.daon.commerce.coupon.config.IssueRequestKafkaConfig as CouponKafkaConfig
import com.daon.commerce.coupon.config.UsageKafkaConfig as CouponUsageKafkaConfig
import com.daon.commerce.coupon.usage.application.port.MessageSignerPort as CouponMessageSignerPort
import com.daon.commerce.coupon.usage.infra.kafka.USAGE_RESULTS_TOPIC as COUPON_RESULTS_TOPIC
import com.daon.commerce.order.config.UsageKafkaConfig as OrderUsageKafkaConfig
import com.daon.commerce.order.outbox.application.port.MessageSignerPort as OrderMessageSignerPort
import com.daon.commerce.order.outbox.infra.kafka.USAGE_COMMANDS_TOPIC as ORDER_COMMANDS_TOPIC

class UsageTopicContractTest :
    DescribeSpec({
        val couponListener = UsageCommandListener::class.java.declaredMethods
            .single { method -> method.name == "on" }
            .getAnnotation(KafkaListener::class.java)
        val orderListener = CouponReplyListener::class.java.declaredMethods
            .single { method -> method.name == "on" }
            .getAnnotation(KafkaListener::class.java)

        describe("쿠폰 사용 명령·결과 토픽 계약") {
            it("명령 토픽은 주문이 발행하는 이름과 쿠폰이 소비하고 선언하는 이름이 같다") {
                ORDER_COMMANDS_TOPIC shouldBe "coupon-usage-commands"
                couponListener.topics.toList() shouldBe listOf(ORDER_COMMANDS_TOPIC)
                CouponUsageKafkaConfig.USAGE_COMMANDS_TOPIC shouldBe ORDER_COMMANDS_TOPIC
            }

            it("결과 토픽은 쿠폰이 발행하는 이름과 주문이 소비하는 이름이 같다") {
                COUPON_RESULTS_TOPIC shouldBe "coupon-usage-results"
                orderListener.topics.toList() shouldBe listOf(COUPON_RESULTS_TOPIC)
                OrderUsageKafkaConfig.USAGE_RESULTS_TOPIC shouldBe COUPON_RESULTS_TOPIC
            }

            it("소비 그룹은 쪽마다 다르고 설계의 이름이다") {
                couponListener.groupId shouldBe "coupon-usage"
                orderListener.groupId shouldBe "order-coupon-results"
                OrderUsageKafkaConfig.USAGE_RESULTS_GROUP shouldBe orderListener.groupId
            }

            it("DLT 이름 규칙과 파티션 수는 양쪽이 선언한 것과 같다") {
                OrderUsageKafkaConfig.DEAD_LETTER_SUFFIX shouldBe CouponKafkaConfig.DEAD_LETTER_SUFFIX
                val orderConfig = OrderUsageKafkaConfig()
                val couponConfig = CouponUsageKafkaConfig()
                orderConfig.usageCommandsTopic().name() shouldBe couponConfig.usageCommandsTopic().name()
                orderConfig.usageCommandsTopic().numPartitions() shouldBe
                    couponConfig.usageCommandsTopic().numPartitions()
                orderConfig.usageResultsDeadLetterTopic().name() shouldBe "$COUPON_RESULTS_TOPIC.DLT"
                orderConfig.usageResultsDeadLetterTopic().numPartitions() shouldBe
                    couponConfig.usageResultsTopic().numPartitions()
            }

            it("서명 헤더 이름은 양쪽과 테스트 도구가 같다") {
                OrderMessageSignerPort.SIGNATURE_HEADER shouldBe CouponMessageSignerPort.SIGNATURE_HEADER
                MessageSignature.HEADER shouldBe CouponMessageSignerPort.SIGNATURE_HEADER
            }
        }
    })
