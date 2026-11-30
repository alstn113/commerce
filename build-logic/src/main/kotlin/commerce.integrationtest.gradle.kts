plugins {
    id("commerce.kotlin")
}

val imagesFile = rootProject.layout.projectDirectory.file("tests/images.properties")
val contractsDirectory = rootProject.layout.projectDirectory.dir("docs/contracts")
val openApiUpdate = providers.gradleProperty("openapi.update").orElse("false")

dependencies {
    testImplementation(project(":tests:support"))
}

tasks.withType<Test>().configureEach {
    inputs.file(imagesFile)
    systemProperty("images.file", imagesFile.asFile.path)
    inputs.dir(contractsDirectory.dir("openapi"))
    inputs.property("openapi.update", openApiUpdate)
    systemProperty("contracts.directory", contractsDirectory.asFile.path)
    systemProperty("openapi.update", openApiUpdate.get())
    systemProperty("junit.jupiter.execution.timeout.testable.method.default", "10 m")
    maxHeapSize = "1g"
}
