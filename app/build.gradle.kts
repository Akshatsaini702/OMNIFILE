plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "com.omnifile.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.omnifile.app"
        minSdk = 29; targetSdk = 35
        versionCode = 10; versionName = "0.10.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        // A public key for sideloaded test builds only. Use a private key before publishing to a store.
        create("sideload") { storeFile = rootProject.file("keystore/sideload.p12"); storePassword = "omnifile"; keyAlias = "omnifile"; keyPassword = "omnifile"; storeType = "PKCS12" }
    }
    buildTypes {
        release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("sideload") }
        debug { signingConfig = signingConfigs.getByName("sideload") }
    }
    splits { abi { isEnable = true; reset(); include("arm64-v8a", "armeabi-v7a", "x86_64"); isUniversalApk = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17"; freeCompilerArgs += listOf("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api", "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi", "-opt-in=androidx.compose.animation.ExperimentalSharedTransitionApi", "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi") }
    buildFeatures { compose = true; buildConfig = true }
    lint { checkReleaseBuilds = false; abortOnError = false }
    packaging { resources { excludes += listOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.md", "META-INF/versions/**", "META-INF/INDEX.LIST", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/AL2.0", "META-INF/LGPL2.1") } }
}
dependencies {
    implementation(project(":engine"))
    implementation(platform(libs.compose.bom))
    androidTestImplementation(platform(libs.compose.bom))
    implementation(libs.activity.compose); implementation(libs.lifecycle.compose); implementation(libs.lifecycle.vm); implementation(libs.navigation)
    implementation(libs.compose.ui); implementation(libs.compose.animation); implementation(libs.compose.foundation); implementation(libs.material3)
    implementation(libs.hilt); ksp(libs.hilt.compiler); implementation(libs.hilt.navigation)
    implementation(libs.room.runtime); implementation(libs.room.ktx); ksp(libs.room.compiler)
    implementation(libs.datastore); implementation(libs.work)
    implementation(libs.coil); implementation(libs.coil.video)
    implementation(libs.media3.exoplayer); implementation(libs.media3.ui)
    implementation(libs.coroutines.play); implementation(libs.zxing)
    implementation(libs.mlkit.scanner); implementation(libs.mlkit.subject)
    androidTestImplementation(libs.androidx.junit); androidTestImplementation(libs.androidx.runner); androidTestImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
