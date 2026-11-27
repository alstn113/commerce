package com.daon.commerce.coupon.firstcome.application.port

import com.daon.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand

interface IssueRequestPublisher {
    fun publish(command: IssueFirstComeCommand)
}
