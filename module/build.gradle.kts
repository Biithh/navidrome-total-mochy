plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

kotlin { jvmToolchain(21) }

dependencies {
    api(project(":sdk:mochy-api"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation(project(":sdk:mochy-bridge"))
}

// read-only check against a real server: .\live-check.ps1 sets the NAVIDROME_* variables and runs this
tasks.register<JavaExec>("liveCheck") {
    group = "verification"
    description = "Checks the module against the Navidrome server in NAVIDROME_URL / NAVIDROME_USER / NAVIDROME_PASS"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.navidrometotal.module.LiveServerCheckKt")
    isIgnoreExitValue = false
}
