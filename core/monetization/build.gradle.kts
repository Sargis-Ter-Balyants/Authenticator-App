import java.net.URI

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}
fun config(name: String, fallback: String = "") = providers.gradleProperty(name).orElse(providers.environmentVariable(name)).getOrElse(fallback)
fun literal(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
val endpoint = config("AUTHVAULT_VERIFY_URL")
val banner = config("AUTHVAULT_BANNER_ID")
val cloudNumber = config("AUTHVAULT_CLOUD_PROJECT_NUMBER")
val privacy = config("AUTHVAULT_PRIVACY_URL")
val terms = config("AUTHVAULT_TERMS_URL")
val product = config("AUTHVAULT_PRODUCT_ID", "premium_lifetime")
android {
    namespace = "com.example.authvault.commerce"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig {
        minSdk = 30
        buildConfigField("String", "PRODUCT", literal(product))
        buildConfigField("String", "VERIFY_URL", literal(endpoint))
        buildConfigField("String", "CLOUD_PROJECT", literal(cloudNumber))
        buildConfigField("String", "PRIVACY_URL", literal(privacy))
        buildConfigField("String", "TERMS_URL", literal(terms))
    }
    buildTypes {
        debug { buildConfigField("String", "BANNER_ID", literal("ca-app-pub-3940256099942544/9214589741")) }
        release { buildConfigField("String", "BANNER_ID", literal(banner)) }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
val checkCommerceRelease by tasks.registering {
    doLast {
        for (url in listOf(endpoint, privacy, terms)) {
            val uri = URI(url)
            require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null && uri.query == null) {
                "Supply production HTTPS AUTHVAULT_VERIFY_URL, AUTHVAULT_PRIVACY_URL and AUTHVAULT_TERMS_URL."
            }
        }
        require(banner.matches(Regex("ca-app-pub-[0-9]{16}/[0-9]{10}")) && !banner.contains("3940256099942544")) { "Set a production AUTHVAULT_BANNER_ID." }
        require(cloudNumber.toLongOrNull()?.let { it > 0 } == true) { "Set AUTHVAULT_CLOUD_PROJECT_NUMBER." }
        require(product == "premium_lifetime") { "Configure premium_lifetime as a non-consumable product." }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(checkCommerceRelease) }
kotlin { jvmToolchain(17) }
dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.material3)
    implementation(libs.lifecycle.compose)
    implementation(libs.coroutines)
    implementation("com.google.android.gms:play-services-ads:24.9.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    releaseImplementation("com.android.billingclient:billing:9.1.0")
    releaseImplementation("com.google.android.play:integrity:1.6.0")
    releaseImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.coroutines.test)
}
