plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
}
android {
    namespace = "com.omnifile.engine"
    compileSdk = 35
    defaultConfig { minSdk = 29; testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"; ndk { abiFilters += setOf("arm64-v8a", "armeabi-v7a", "x86_64") } }
    packaging { resources { excludes += listOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.md", "META-INF/versions/**", "META-INF/INDEX.LIST", "META-INF/AL2.0", "META-INF/LGPL2.1") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
}
dependencies {
    api(libs.core.ktx)
    api(libs.coroutines)
    api(libs.serialization)
    api(libs.exifinterface)
    implementation(libs.coroutines.play)
    api(libs.pdfbox)
    api(libs.poi)
    implementation(libs.poi.ooxml)
    implementation(libs.poi.scratchpad)
    implementation(libs.aalto)
    implementation(libs.stax)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(variantOf(libs.zstd) { artifactType("aar") })
    testImplementation(libs.zstd)
    implementation(libs.zip4j)
    implementation(libs.junrar)
    api(libs.androidsvg)
    implementation(libs.snakeyaml)
    implementation(libs.zxing)
    api(libs.mlkit.text)
    api(libs.mlkit.text.hi)
    api(libs.ffmpeg)
    implementation(libs.media3.transformer)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit); androidTestImplementation(libs.androidx.runner)
    testImplementation("org.json:json:20240303")
}
