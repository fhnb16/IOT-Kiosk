plugins {
    id("com.android.application") version "9.5.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}

val ktlintCli by configurations.creating
val detektCli by configurations.creating
dependencies {
    ktlintCli("com.pinterest.ktlint:ktlint-cli:1.8.0:all@jar")
    detektCli("dev.detekt:detekt-cli:2.0.0-alpha.7:all@jar")
}

for ((taskName, cli, arguments) in listOf(
    Triple("ktlintCheck", ktlintCli, listOf("app/src/**/*.kt")),
    Triple("ktlintFormat", ktlintCli, listOf("--format", "app/src/**/*.kt")),
    Triple("detekt", detektCli, listOf("--input", "app/src", "--build-upon-default-config", "--config", "gradle/detekt.yml")),
)) {
    tasks.register<JavaExec>(taskName) {
        group = "verification"
        classpath = cli
        args(arguments)
        // A single executable jar supplies its own Main-Class to JavaExec.
    }
}
