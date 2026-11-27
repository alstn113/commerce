package com.daon.commerce.coupon.firstcome.application.port

import com.daon.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand

interface IssueRequestPublishPort {
    fun publish(command: IssueFirstComeCommand)
}
