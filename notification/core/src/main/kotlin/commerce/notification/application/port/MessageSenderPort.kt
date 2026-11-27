package commerce.notification.application.port

/** 문자·푸시 업체. idempotencyKey = 알림 ID라, 업체가 지원하면 재전송이 두 번 발송되지 않습니다. */
interface MessageSenderPort {
    fun send(userId: Long, message: String, idempotencyKey: String)
}
