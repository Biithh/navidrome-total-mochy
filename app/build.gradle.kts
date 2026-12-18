import java.util.Properties
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension

plugins {
    id("com.android.application")
}

// the pack's signing key. Mochy remembers the certificate a pack was first approved with, so releases
// must always be signed with the same key. Its details live outside the project (never in git):
// %USERPROFILE%\.navidrome-total-signing\keystore.properties, or the file named by -PsigningProps=...
// Without it the build falls back to this computer's debug key, fine for trying things out.
val signingProps = Properties().apply {
    val file = (findProperty("signingProps") as String?)?.let(::File)
        ?: File(System.getProperty("user.home"), ".navidrome-total-signing/keystore.properties")
    if (file.isFile) file.inputStream().use(::load)
}

extensions.configure<ApplicationExtension> {
    namespace = "com.navidrometotal.pack"

    if (signingProps.getProperty("storeFile") != null) {
        signingConfigs.create("release") {
            storeFile = File(signingProps.getProperty("storeFile"))
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }
    compileSdk = 36

    defaultConfig {
        applicationId = "com.navidrometotal.pack"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "1.1.0"
    }

    buildTypes {
        release {
            // Mochy loads the entry class by name, so nothing may be renamed or stripped
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    lint {
        checkReleaseBuilds = false
    }

    packaging {
        resources {
            excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module")
        }
    }
}

kotlin {
    jvmToolchain(21)
}

val packCompiler by configurations.creating

dependencies {
    implementation(project(":sdk:mochy-api"))
    implementation(project(":sdk:mochy-bridge"))
    implementation(project(":module"))
    packCompiler(project(":sdk:mochy-pack"))
}

// the servers this pack may talk to. Mochy lets a community pack reach only the hosts it lists in
// assets/mochy-domains.txt; with none listed, each listener approves their own (public HTTPS) server
// on the module's page. Build for given servers with  -PnavidromeDomains=music.example.com,other.org
val domains: List<String> = (findProperty("navidromeDomains") as String?).orEmpty()
    .split(',', ' ', ';').map { it.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore(':') }
    .filter { it.isNotEmpty() }.distinct()
domains.forEach { require(Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$").matches(it)) { "Not a host name: $it" } }
require(domains.size <= 64) { "Mochy reads at most 64 hosts" }

abstract class DomainsTask : DefaultTask() {
    @get:Input abstract val hosts: ListProperty<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction fun write() {
        val dir = outputDir.get().asFile
        dir.deleteRecursively()
        dir.mkdirs()
        if (hosts.get().isNotEmpty()) dir.resolve("mochy-domains.txt").writeText(hosts.get().joinToString("\n", postfix = "\n"))
    }
}

val writeDomains = tasks.register<DomainsTask>("writeMochyDomains") {
    hosts.set(domains)
    outputDir.set(layout.buildDirectory.dir("generated/mochyDomains"))
}

extensions.configure<ApplicationAndroidComponentsExtension> {
    onVariants { variant -> variant.sources.assets?.addGeneratedSourceDirectory(writeDomains, DomainsTask::outputDir) }
}

// builds the APK, then wraps it with pack.json into dist/navidrome-total.mochypck
// (or dist/navidrome-total-<first host>.mochypck when built for given servers)
tasks.register<JavaExec>("mochyPack") {
    group = "mochy"
    description = "Builds the .mochypck in dist/"
    dependsOn("assembleRelease", ":sdk:mochy-pack:jar")
    classpath = packCompiler
    mainClass.set("com.mochyy.mochymusic.pack.PackCli")
    val apkFile = layout.buildDirectory.file("outputs/apk/release/app-release.apk")
    val outName = if (domains.isEmpty()) "navidrome-total.mochypck" else "navidrome-total-${domains.first()}.mochypck"
    val outFile = rootProject.layout.projectDirectory.file("dist/$outName")
    doFirst {
        args = listOf(
            "--spec", rootProject.file("pack.json").absolutePath,
            "--apk", apkFile.get().asFile.absolutePath,
            "--out", outFile.asFile.absolutePath,
        )
    }
}
