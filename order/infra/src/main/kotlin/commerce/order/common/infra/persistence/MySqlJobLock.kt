package commerce.order.common.infra.persistence

import commerce.order.common.application.port.JobLockPort
import org.springframework.stereotype.Component
import javax.sql.DataSource

/**
 * MySQL 이름 잠금(GET_LOCK). 잠금은 커넥션에 붙으므로, 돌던 인스턴스가 죽으면 커넥션이 끊기며 저절로 풀립니다(임대 기한 불필요).
 * 배치가 도는 동안 커넥션 하나를 쥡니다. 잠그는 배치가 동시에 돌 수 있는 수(스케줄러 스레드 수)만큼 풀에 여유를 둡니다.
 * 알려진 한계: 잠금 커넥션만 끊기면(장애 조치·wait_timeout) 일하는 중에 잠금이 풀려 다른 대가 같은 배치를 시작할 수 있습니다
 * (돈이 움직이는 조치는 멱등키가 고정이라 한 번, 대사 기록·경보만 두 벌). 잠금 이름은 DB가 아니라 MySQL 서버 단위라 환경마다 서버를 나눕니다.
 */
@Component
class MySqlJobLock(private val ds: DataSource) : JobLockPort {
    override fun runAlone(name: String, block: () -> Unit): Boolean = ds.connection.use { c ->
        val got = c.prepareStatement("SELECT GET_LOCK(?, 0)").use { s -> s.setString(1, name); s.executeQuery().use { it.next() && it.getInt(1) == 1 } }
        if (!got) return false
        try {
            block()
        } finally {
            c.prepareStatement("SELECT RELEASE_LOCK(?)").use { s -> s.setString(1, name); s.executeQuery().close() }
        }
        true
    }
}
