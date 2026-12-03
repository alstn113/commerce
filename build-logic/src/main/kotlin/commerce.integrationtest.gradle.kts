plugins {
    id("commerce.kotlin")
}

val imagesFile = rootProject.layout.projectDirectory.file("tests/images.properties")
val contractsDirectory = rootProject.layout.projectDirectory.dir("docs/contracts")

dependencies {
    testImplementation(project(":tests:support"))
}

// 왜: 컨테이너·Spring 컨텍스트를 띄우는 시험을 따로 모아 `test`는 Docker 없이 빨리 돌게 함
val integrationTest = testing.suites.register<JvmTestSuite>("integrationTest") {
    dependencies {
        implementation(project())
    }
    targets.configureEach {
        testTask.configure {
            shouldRunAfter(tasks.named("test"))
        }
    }
}

configurations["integrationTestImplementation"].extendsFrom(configurations["testImplementation"])
configurations["integrationTestRuntimeOnly"].extendsFrom(configurations["testRuntimeOnly"])

kotlin.target.compilations.named("integrationTest") {
    associateWith(kotlin.target.compilations.getByName("main"))
}

tasks.named("check") {
    dependsOn(integrationTest)
}

tasks.withType<Test>().configureEach {
    inputs.file(imagesFile)
    systemProperty("images.file", imagesFile.asFile.path)
    inputs.dir(contractsDirectory.dir("openapi"))
    systemProperty("contracts.directory", contractsDirectory.asFile.path)
    systemProperty("junit.jupiter.execution.timeout.testable.method.default", "10 m")
    maxHeapSize = "1g"
}
