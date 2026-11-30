plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

fun setting(name: String) = providers.gradleProperty(name).orElse(providers.environmentVariable(name)).orNull.orEmpty()
val releaseId = setting("AUTHVAULT_APP_ID")
val adId = setting("AUTHVAULT_ADMOB_ID")
val storeFilePath = setting("AUTHVAULT_SIGNING_STORE")

android {
    namespace = "com.example.authvault"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig {
        applicationId = releaseId.ifBlank { "com.example.authvault" }
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if (storeFilePath.isNotBlank()) create("upload") {
            storeFile = file(storeFilePath)
            storePassword = setting("AUTHVAULT_STORE_PASSWORD")
            keyAlias = setting("AUTHVAULT_KEY_ALIAS")
            keyPassword = setting("AUTHVAULT_KEY_PASSWORD")
        }
    }
    buildTypes {
        debug {
            manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
        }
        release {
            manifestPlaceholders["admobAppId"] = adId
            signingConfig = signingConfigs.findByName("upload")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true; buildConfig = true }
}
kotlin { jvmToolchain(17) }

val validatePublication by tasks.registering {
    doLast {
        require(releaseId.isNotBlank() && !releaseId.startsWith("com.example.")) { "Set AUTHVAULT_APP_ID to the production package name." }
        require(adId.matches(Regex("ca-app-pub-[0-9]{16}~[0-9]{10}")) && !adId.contains("3940256099942544")) { "Set a production AUTHVAULT_ADMOB_ID." }
        require(setting("AUTHVAULT_SUPPORT_EMAIL").matches(Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))) { "Set AUTHVAULT_SUPPORT_EMAIL." }
        require(listOf("AUTHVAULT_SIGNING_STORE", "AUTHVAULT_STORE_PASSWORD", "AUTHVAULT_KEY_ALIAS", "AUTHVAULT_KEY_PASSWORD").all { setting(it).isNotBlank() }) { "Configure the Play upload signing key." }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(validatePublication) }
dependencies {
    implementation(project(":core:otp"))
    implementation(project(":data:vault"))
    implementation(project(":feature:transfer"))
    implementation(project(":core:monetization"))
    implementation(platform(libs.compose.bom))
    implementation(libs.material3)
    implementation(libs.activity.compose)
    implementation(libs.fragment)
    implementation(libs.navigation)
    implementation(libs.lifecycle.compose)
    implementation(libs.viewmodel)
    implementation(libs.datastore)
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation(libs.coroutines)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
