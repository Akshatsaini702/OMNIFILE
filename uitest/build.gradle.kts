// Drives the installed release app from outside, the way a person would.
plugins { alias(libs.plugins.android.library); alias(libs.plugins.kotlin.android) }
android {
    namespace = "com.omnifile.uitest"; compileSdk = 35
    defaultConfig { minSdk = 29; testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { androidTestImplementation(libs.androidx.junit); androidTestImplementation(libs.androidx.runner); androidTestImplementation(libs.uiautomator) }
