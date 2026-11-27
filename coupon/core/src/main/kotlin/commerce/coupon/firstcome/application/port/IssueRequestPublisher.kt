package commerce.coupon.firstcome.application.port

import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand

interface IssueRequestPublisher {
    fun publish(command: IssueFirstComeCommand)
}
