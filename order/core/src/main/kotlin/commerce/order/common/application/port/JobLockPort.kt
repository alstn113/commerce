package commerce.order.common.application.port

/** 여러 인스턴스 중 한 대만 돌아야 하는 배치(대사·만료·재조회)를 위한 잠금. 이미 누가 돌고 있으면 block을 건너뜁니다. */
interface JobLockPort {
    /** @return block을 실행했으면 true */
    fun runAlone(name: String, block: () -> Unit): Boolean
}
