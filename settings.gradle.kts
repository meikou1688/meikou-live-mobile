pluginManagement {
  repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
  }
}

@Suppress("UnstableApiUsage")
dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    // RootEncoder（直播推流函式庫）先編譯到本機 Maven，見 scripts/build-rootencoder.sh
    mavenLocal {
      content { includeGroup("com.github.pedroSG94") }
    }
    google()
    mavenCentral()
  }
}

rootProject.name = "MeikouLiveMobile"
include(":app")
