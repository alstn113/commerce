plugins {
    id("commerce.kotlin")
    `java-library`
}

dependencies {
    api(libs.spring.boot.starter.test)
    api(libs.testcontainers.mysql)
    // 왜: DataCleaner를 쓰는 모듈만 JDBC를 들이고, DB 없는 모듈(catalog·gateway)의 시험에는 DataSource 자동 설정이 따라붙지 않게 함
    compileOnly(libs.spring.boot.starter.jdbc)
}
