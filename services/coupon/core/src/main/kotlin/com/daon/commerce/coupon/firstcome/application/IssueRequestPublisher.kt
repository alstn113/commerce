package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand

interface IssueRequestPublisher {
    fun publish(command: IssueFirstComeCommand)
}
