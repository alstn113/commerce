rootProject.name = "commerce"

val projectFlags = mutableMapOf<String, Set<String>>()

fun includeWithFlags(
    path: String,
    vararg flags: String,
) {
    include(path)
    projectFlags[path] = flags.toSet()
}

includeWithFlags(":order:core", "kotlin", "core")
includeWithFlags(":order:infra", "kotlin", "infra", "kafka")
includeWithFlags(":order:app", "kotlin", "app", "kafka")

includeWithFlags(":coupon:core", "kotlin", "core")
includeWithFlags(":coupon:infra", "kotlin", "infra", "kafka", "redis")
includeWithFlags(":coupon:app", "kotlin", "app", "kafka", "redis")

includeWithFlags(":notification:core", "kotlin", "core")
includeWithFlags(":notification:infra", "kotlin", "infra")
includeWithFlags(":notification:app", "kotlin", "app", "kafka")

includeWithFlags(":system-test", "kotlin", "system-test")

gradle.extra["projectFlags"] = projectFlags
