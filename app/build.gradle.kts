plugins {
    id("com.android.application") version "8.9.2"
    id("org.jetbrains.kotlin.android") version "2.1.20"
}
android {
    namespace="io.github.raster0x2a.ringsynclink"
    compileSdk=35
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId="io.github.raster0x2a.ringsynclink"
        minSdk=33
        targetSdk=35
        versionCode=40
        versionName="0.24.4"
    }
}
