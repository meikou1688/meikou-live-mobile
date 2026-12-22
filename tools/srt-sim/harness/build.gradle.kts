plugins { kotlin("jvm") version "2.2.0"; application }
repositories { mavenCentral() }
dependencies {
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
  implementation("io.ktor:ktor-network:3.5.2")
  implementation("io.ktor:ktor-network-tls:3.5.2")
}
kotlin { jvmToolchain(21) }
application { mainClass.set("HarnessKt") }
