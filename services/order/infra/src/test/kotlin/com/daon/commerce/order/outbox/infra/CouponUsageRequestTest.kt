package com.daon.commerce.order.outbox.infra

import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.ReleaseReason
import com.daon.commerce.order.outbox.infra.coupon.dto.CouponUsageRequest
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

class CouponUsageRequestTest :
    DescribeSpec({
        val jsonMapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()

        describe("outbox 저장 본문") {
            it("명령 본문은 이미 저장된 행과 같은 JSON 모양이다") {
                val release = CouponUsageRequest.from(CouponCommand.Release(ReleaseReason.PAYMENT_FAILED))
                jsonMapper.writeValueAsString(release) shouldBe """{"reason":"PAYMENT_FAILED","seq":3}"""
                val written = jsonMapper.writeValueAsString(CouponUsageRequest.from(CouponCommand.Confirm(1)))
                written shouldBe """{"discountAmount":1,"seq":2}"""
                jsonMapper.readValue(written, CouponUsageRequest.typeOf("confirm")).toCommand() shouldBe
                    CouponCommand.Confirm(1)
            }
        }
    })
