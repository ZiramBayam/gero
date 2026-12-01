plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.gero.personal"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.gero.personal"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }
}

dependencies {
    testImplementation(libs.junit)
}
