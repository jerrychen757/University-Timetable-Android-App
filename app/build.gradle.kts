import com.czy.timetable.ads.AdMobKeys
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    // 1. 這裡改成 ksp，徹底告別會當機的 kapt
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.compose)
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    FileInputStream(localPropertiesFile).use {
        localProperties.load(it)
    }
}

// local.properties only. This project does not read AdMob IDs from the environment.
val admobAppId: String? = localProperties.getProperty("admob.app.id")
val admobRewardedUnitId: String? = localProperties.getProperty("admob.rewarded.unit.id")
val adsEnabled: Boolean = AdMobKeys.adsEnabled(admobAppId, admobRewardedUnitId)
val manifestAdMobAppId: String = AdMobKeys.manifestAppId(admobAppId)
val rewardedUnitIdForBuild: String = AdMobKeys.rewardedUnitIdForBuild(admobAppId, admobRewardedUnitId)

android {
    namespace = "com.czy.timetable"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.czy.timetable"
        minSdk = 24
        targetSdk = 36
        versionCode = 6
        versionName = "1.0.5"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Placeholder sample app id when no real app id is configured, so the
        // Mobile Ads SDK still has APPLICATION_ID and does not crash.
        manifestPlaceholders["admobAppId"] = manifestAdMobAppId
        buildConfigField("boolean", "ADS_ENABLED", adsEnabled.toString())
        buildConfigField("String", "ADMOB_REWARDED_UNIT_ID", javaStringLiteral(rewardedUnitIdForBuild))
    }

    buildTypes {
        debug {
            // Debug does not swap in Google's sample rewarded unit id.
            // When ADS_ENABLED is true, debug requests the same unit id as release
            // (the value from local.properties). Register a test device in AdMob
            // while developing so those requests are not counted as real traffic.
        }
        release {
            // 建議在上架前將 isMinifyEnabled 設為 true，開啟 R8 混淆與最佳化，能縮小 App 體積並提升 Compose 效能
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }

    // 2. 這是最重要的新增！告訴系統我們要使用 Jetpack Compose 來畫畫面
    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        getByName("test") {
            // Same AdMobKeys.kt the buildscript uses, so unit tests cover the flag.
            java.srcDir(rootProject.file("buildSrc/src/main/kotlin"))
        }
    }
}

androidComponents {
    onVariants { variant ->
        if (!adsEnabled) {
            // Drops MobileAdsInitProvider so a public build does not initialize ads.
            variant.sources.manifests.addStaticManifestFile("manifests/no-ads/AndroidManifest.xml")
        }
    }
}

fun javaStringLiteral(value: String): String {
    val escaped = buildString {
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(ch)
            }
        }
    }
    return "\"$escaped\""
}

ksp {
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation("androidx.datastore:datastore-preferences:1.0.0")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)

    // 3. 補上 Compose 畫面的核心依賴 (直接寫明字串最安全)
    val composeBom = platform("androidx.compose:compose-bom:2024.02.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("com.google.android.gms:play-services-ads:25.5.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.glance:glance-appwidget:1.1.1")

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)

    // 4. Room 資料庫 (這裡也改用 ksp！)
    val room_version = "2.8.5"
    implementation("androidx.room:room-runtime:$room_version")
    implementation("androidx.room:room-ktx:$room_version")
    ksp("androidx.room:room-compiler:$room_version")


}