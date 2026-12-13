plugins {
    id("com.android.application") version "8.9.2"
    id("org.jetbrains.kotlin.android") version "2.1.20"
}
android {
    namespace="jp.ringping.link"
    compileSdk=35
    defaultConfig {
        applicationId="jp.ringping.link"
        minSdk=33
        targetSdk=35
        versionCode=25
        versionName="0.17.0"
    }
}
