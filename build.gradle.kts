import io.spring.gradle.dependencymanagement.dsl.DependencyManagementExtension
import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    kotlin("jvm") version "1.9.25" apply false
    kotlin("plugin.spring") version "1.9.25" apply false
    id("org.springframework.boot") version "3.5.3" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
}

// 실제 모듈만(order·coupon·notification은 폴더일 뿐)
configure(subprojects.filter { it.path.count { c -> c == ':' } == 2 || it.path == ":system-test" }) {
    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "org.jetbrains.kotlin.plugin.spring") // @Service·@Transactional 클래스를 프록시할 수 있게 열어 둠
    apply(plugin = "io.spring.dependency-management")
    if (name == "app") apply(plugin = "org.springframework.boot")

    repositories { mavenCentral() }

    extensions.configure<DependencyManagementExtension> { imports { mavenBom(SpringBootPlugin.BOM_COORDINATES) } }
    extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
        jvmToolchain(17)
        compilerOptions { freeCompilerArgs.add("-Xjsr305=strict") }
    }

    dependencies {
        "implementation"("org.jetbrains.kotlin:kotlin-reflect")
        "testImplementation"("io.kotest:kotest-runner-junit5:5.9.1")
        "testImplementation"("io.kotest:kotest-assertions-core:5.9.1")
        "testImplementation"("io.mockk:mockk:1.13.17")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        systemProperty("api.version", "1.44") // Docker 29 + Testcontainers
    }
}

// core = domain + application: Spring은 공급자 중립 추상화(context·tx·dao)만. JDBC·웹·Kafka·Jackson을 import하면 컴파일 오류.
listOf("order", "coupon", "notification").forEach { svc ->
    project(":$svc:core") {
        dependencies {
            "implementation"("org.springframework:spring-context")
            "implementation"("org.springframework:spring-tx")
            "implementation"("org.slf4j:slf4j-api")
        }
    }
    project(":$svc:infra") {
        dependencies {
            "implementation"(project(":$svc:core"))
            "implementation"("org.springframework.boot:spring-boot-starter-jdbc")
            "implementation"("com.fasterxml.jackson.module:jackson-module-kotlin")
            "implementation"("org.flywaydb:flyway-core")
            "implementation"("org.flywaydb:flyway-mysql")
            "runtimeOnly"("com.mysql:mysql-connector-j")
        }
    }
    project(":$svc:app") {
        dependencies {
            "implementation"(project(":$svc:core"))
            "implementation"(project(":$svc:infra")) // 조립 모듈만 구현을 모읍니다
            "implementation"("org.springframework.boot:spring-boot-starter-web")
            "implementation"("org.springframework.boot:spring-boot-starter-jdbc")
            "implementation"("com.fasterxml.jackson.module:jackson-module-kotlin")
        }
        tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") { archiveFileName.set("$svc-service.jar") }
    }
}

project(":order:infra") {
    dependencies {
        "implementation"("org.springframework:spring-web") // 쿠폰 서비스 HTTP(RestClient)
        "implementation"("org.springframework.kafka:spring-kafka")
    }
}
project(":order:app") { dependencies { "implementation"("org.springframework.kafka:spring-kafka") } }
// 선착순 쿠폰(로드맵 2단계): 응모 판정 Redis, 발급 요청 Kafka
listOf(":coupon:infra", ":coupon:app").forEach { p -> project(p) { dependencies {
    "implementation"("org.springframework.kafka:spring-kafka")
    "implementation"("org.springframework.boot:spring-boot-starter-data-redis")
} } }
project(":notification:app") { dependencies { "implementation"("org.springframework.kafka:spring-kafka") } }

// 세 서비스를 한 JVM에 각자 포트로 띄우는 통합·API·인수 테스트와 경계 규칙 테스트
project(":system-test") {
    dependencies {
        listOf("order", "coupon", "notification").forEach { svc ->
            listOf("core", "infra", "app").forEach { "testImplementation"(project(":$svc:$it")) }
        }
        "testImplementation"("org.springframework.boot:spring-boot-starter-test")
        "testImplementation"("org.springframework.boot:spring-boot-starter-web")
        "testImplementation"("org.springframework.boot:spring-boot-starter-jdbc")
        "testImplementation"("org.springframework.kafka:spring-kafka")
        "testImplementation"("org.springframework.boot:spring-boot-starter-data-redis")
        "testImplementation"("com.fasterxml.jackson.module:jackson-module-kotlin")
        "testImplementation"("org.testcontainers:mysql")
        "testImplementation"("org.testcontainers:kafka")
        "testRuntimeOnly"("com.mysql:mysql-connector-j")
    }
    // E2E는 앱 4개를 따로 띄우고 스케줄러를 켠 채 둡니다. 통합 테스트(앱 3개)와 한 JVM에 섞이면 메모리·시간이 서로 흔들리므로 작업을 나눕니다.
    tasks.named<Test>("test") { exclude("commerce/e2e/**"); maxHeapSize = "1g" }
    val e2e = tasks.register<Test>("e2eTest") {
        description = "서비스 넷(주문 2대·쿠폰·알림)을 띄워 HTTP로만 흐름을 확인"
        group = "verification"
        testClassesDirs = project.the<SourceSetContainer>()["test"].output.classesDirs
        classpath = project.the<SourceSetContainer>()["test"].runtimeClasspath
        include("commerce/e2e/**")
        maxHeapSize = "1g"
        shouldRunAfter("test")
    }
    tasks.named("check") { dependsOn(e2e) }
}
