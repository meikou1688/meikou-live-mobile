import java.util.Properties

plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.plugin.compose")
}

// 發佈版簽章：keystore/release.properties 存在時使用正式金鑰，否則用 debug 金鑰
val releaseProps = Properties().apply {
  val f = rootProject.file("keystore/release.properties")
  if (f.exists()) f.inputStream().use { load(it) }
}

android {
  namespace = "com.meikou.live"
  compileSdk {
    version = release(37) { minorApiLevel = 1 }
  }

  defaultConfig {
    applicationId = "com.meikou.live"
    minSdk = 24
    targetSdk = 36
    versionCode = 43
    versionName = "0.9.7"
    // 在 Android 模擬器上跑的測試（app/src/androidTest）：電腦上的 Java 測不到 Android 自己的網路行為
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    if (releaseProps.isNotEmpty()) {
      create("release") {
        storeFile = rootProject.file(releaseProps.getProperty("storeFile"))
        storePassword = releaseProps.getProperty("storePassword")
        keyAlias = releaseProps.getProperty("keyAlias")
        keyPassword = releaseProps.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      signingConfig = if (releaseProps.isNotEmpty()) signingConfigs.getByName("release")
                      else signingConfigs.getByName("debug")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
  }

  packaging {
    resources.excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/*.kotlin_module")
  }
}

kotlin {
  compilerOptions {
    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
  }
}

dependencies {
  implementation("com.github.pedroSG94:library:2.8.2")
  // 內建 Tailscale（tailnet/ 用 gomobile 編成，scripts/build-tailnet.sh）
  implementation(files("libs/tailnet.aar"))

  implementation(platform("androidx.compose:compose-bom:2026.11.01"))
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.foundation:foundation")
  implementation("androidx.compose.material3:material3")
  implementation("androidx.activity:activity-compose:1.13.0")
  implementation("androidx.core:core-ktx:1.19.1")
  // 掃描導播機的 QR Code（Google Play 服務內建掃描器，不需要相機權限）
  implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
  // 產生 QR 碼小工具
  implementation("com.google.zxing:core:3.5.3")

  testImplementation("junit:junit:4.13.2")
  testImplementation("org.json:json:20250517")
  androidTestImplementation("androidx.test:runner:1.7.0")
  androidTestImplementation("androidx.test.ext:junit:1.3.0")
  // 逐一檢查每個畫面的版面（ScreenLayoutDeviceTest）
  androidTestImplementation(platform("androidx.compose:compose-bom:2026.11.01"))
  androidTestImplementation("androidx.compose.ui:ui-test-junit4")
  debugImplementation("androidx.compose.ui:ui-test-manifest")
}
