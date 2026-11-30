plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

val ktlintTool by configurations.creating
val detektTool by configurations.creating
dependencies {
    ktlintTool("com.pinterest.ktlint:ktlint-cli:1.7.1:all")
    detektTool("io.gitlab.arturbosch.detekt:detekt-cli:1.23.8:all")
}
tasks.register<JavaExec>("ktlintCheck") {
    classpath = ktlintTool
    mainClass.set("com.pinterest.ktlint.Main")
    args("**/src/**/*.kt", "!**/build/**", "!**/node_modules/**")
}
tasks.register<JavaExec>("ktlintFormat") {
    classpath = ktlintTool
    mainClass.set("com.pinterest.ktlint.Main")
    args("--format", "**/src/**/*.kt", "!**/build/**", "!**/node_modules/**")
}
tasks.register<JavaExec>("detekt") {
    classpath = detektTool
    mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
    args("--input", "app/src,core,data,feature", "--excludes", "**/build/**", "--config", "config/detekt.yml", "--parallel")
}
