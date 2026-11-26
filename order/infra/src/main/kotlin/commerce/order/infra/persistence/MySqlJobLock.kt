package commerce.order.infra.persistence

import commerce.order.application.JobLockPort
import org.springframework.stereotype.Component
import javax.sql.DataSource

/**
 * MySQL 이름 잠금(GET_LOCK). 잠금은 커넥션에 붙으므로, 돌던 인스턴스가 죽으면 커넥션이 끊기며 저절로 풀립니다(임대 기한 불필요).
 * 배치가 도는 동안 커넥션 하나를 쥡니다. 잠그는 배치가 동시에 돌 수 있는 수(스케줄러 스레드 수)만큼 풀에 여유를 둡니다.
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
