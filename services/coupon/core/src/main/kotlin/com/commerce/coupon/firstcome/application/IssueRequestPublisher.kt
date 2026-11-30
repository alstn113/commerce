package com.commerce.coupon.firstcome.application

import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand

interface IssueRequestPublisher {
    fun publish(command: IssueFirstComeCommand)
}
