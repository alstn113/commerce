package commerce.order.common.application.port

interface JobLockPort {
    fun runAlone(
        name: String,
        block: () -> Unit,
    ): Boolean
}
