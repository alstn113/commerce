package commerce.notification.application

/** 발송 한도. config가 설정 값으로 만듭니다. */
data class DispatchPolicy(val maxAttempts: Int)
