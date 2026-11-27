package commerce.coupon.firstcome.application.port

import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand

/** 발급 요청을 큐에 넣음. 확인(ack)을 못 받으면 예외(결과는 "모름": 늦게 들어갔을 수 있음). */
interface IssueRequestPublisher {
    fun publish(r: IssueFirstComeCommand)
}
