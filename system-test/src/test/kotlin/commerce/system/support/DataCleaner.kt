package commerce.system.support

import org.springframework.jdbc.core.simple.JdbcClient

/**
 * 테스트마다 DB를 비웁니다. 테이블 목록을 손으로 적지 않고 information_schema에서 읽습니다:
 * 새 테이블을 만들고 여기를 안 고쳐도 빠지지 않습니다(heymoa의 PostgresDataCleaner 방식). Flyway 이력은 남깁니다.
 */
object DataCleaner {
    fun clean(db: JdbcClient) {
        val tables = db.sql(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE' AND table_name <> 'flyway_schema_history'",
        ).query(String::class.java).list()
        check(tables.isNotEmpty()) { "정리할 테이블이 없음: 스키마가 안 만들어졌거나 다른 DB를 보고 있음" }
        tables.forEach { db.sql("TRUNCATE TABLE `$it`").update() }
    }
}
