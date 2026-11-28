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
    versionCode = 1
    versionName = "0.1.0"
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

  implementation(platform("androidx.compose:compose-bom:2026.11.01"))
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.foundation:foundation")
  implementation("androidx.compose.material3:material3")
  implementation("androidx.activity:activity-compose:1.13.0")
  implementation("androidx.core:core-ktx:1.19.1")
}
