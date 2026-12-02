package com.commerce.order.payment.application.dto

import com.commerce.order.outbox.domain.CouponCommandReference
import com.commerce.order.outbox.domain.CouponReply

data class ReceiveCouponReplyCommand(val reference: CouponCommandReference, val reply: CouponReply)
