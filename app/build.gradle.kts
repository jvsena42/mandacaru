import com.android.build.api.variant.impl.VariantOutputImpl
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) load(file.inputStream())
}

fun signingProperty(key: String): String? = localProperties.getProperty(key) ?: System.getenv(key)

/**
 * Fails the build unless each .so inside a native library matches its pins file
 * (gradle/floresta-ffi.sha256, gradle/pubky-core-ffi.sha256). These are the hashes
 * the library's release publishes, so they can be checked against an independent
 * rebuild of that release. The AAR, .module and .pom files themselves are
 * pinned in gradle/verification-metadata.xml, which Gradle checks for every
 * configuration.
 *
 * The AAR checked here comes from the release runtime classpath, i.e. the
 * file that is packaged, not from a separate resolution.
 */
abstract class VerifyNativeLibrary : DefaultTask() {
    @get:InputFiles
    abstract val aar: ConfigurableFileCollection

    @get:Input
    abstract val expectedFileName: Property<String>

    @get:InputFile
    abstract val pins: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val pinsName = "gradle/${pins.get().asFile.name}"
        val expected = pins.get().asFile.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .associate { line ->
                val parts = line.split(Regex("\\s+"), limit = 2)
                if (parts.size != 2 || !parts[0].matches(Regex("[0-9a-fA-F]{64}"))) {
                    throw GradleException("$pinsName: expected '<sha256>  <path>', got '$line'")
                }
                parts[1] to parts[0].lowercase()
            }
        val files = aar.files
        if (files.size != 1 || files.single().name != expectedFileName.get()) {
            throw GradleException(
                "Expected exactly ${expectedFileName.get()} on the release runtime classpath, " +
                    "got: ${files.joinToString { it.name }}",
            )
        }
        val file = files.single()
        val actual = ZipFile(file).use { zip ->
            zip.entries().asSequence()
                .filter { it.name.endsWith(".so") }
                .associate { it.name to sha256(zip.getInputStream(it).readBytes()) }
        }
        val problems = buildList {
            expected.forEach { (name, hash) ->
                when (val got = actual[name]) {
                    null -> add("$name: pinned but not in ${file.name}")
                    hash -> Unit
                    else -> add("$name: expected $hash, got $got")
                }
            }
            (actual.keys - expected.keys).forEach { add("$it: in ${file.name} but not pinned") }
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "${file.name} does not match $pinsName:\n" +
                    problems.joinToString("\n") { "  $it" },
            )
        }
        report.get().asFile.writeText(actual.entries.joinToString("\n") { "${it.value}  ${it.key}" } + "\n")
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

val appVersionName = "0.17.5"

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.detekt)
}

android {
    namespace = "com.github.jvsena42.mandacaru"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.github.jvsena42.mandacaru"
        minSdk = 29
        targetSdk = 36
        versionCode = 45
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += "arm64-v8a"
            abiFilters += "x86_64"
        }
    }

    signingConfigs {
        val keystoreFile = signingProperty("KEYSTORE_FILE")
        if (keystoreFile != null) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = signingProperty("KEYSTORE_PASSWORD")
                keyAlias = signingProperty("KEY_ALIAS")
                keyPassword = signingProperty("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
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
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    lint {
        lintConfig = file("lint.xml")
    }
    // Both native libraries are published already stripped, with their SHA-256.
    // Packaging them untouched keeps the APK's copy byte-identical to the release
    // (checkable by unzipping the APK) and needs no NDK on the build machine.
    packaging {
        jniLibs.keepDebugSymbols += "**/libflorestad_ffi.so"
        jniLibs.keepDebugSymbols += "**/libpubkycore.so"
    }
}

androidComponents {
    onVariants { variant ->
        // AGP 9 removed the legacy applicationVariants output API; the APK file
        // name is now set through the internal VariantOutputImpl.
        variant.outputs.forEach { output ->
            (output as? VariantOutputImpl)?.outputFileName?.set("Mandacaru-$appVersionName.apk")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
    }
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom("$rootDir/config/detekt/detekt.yml")
    parallel = true
    source.setFrom(
        "src/main/java/com/github/jvsena42/mandacaru"
    )
}

// The native node library, pinned by version (gradle/libs.versions.toml) and by
// hash (gradle/verification-metadata.xml for the published files,
// gradle/floresta-ffi.sha256 for the .so inside). For a locally built library:
//   ./gradlew installDebug -PflorestaFfiLocal=true -PflorestaFfiVersion=0.0.0-local \
//       --dependency-verification=off
// which resolves it from mavenLocal() and skips both checks. Release tasks refuse it.
val florestaFfiLocal = providers.gradleProperty("florestaFfiLocal")
    .map { it.toBoolean() }
    .getOrElse(false)
val florestaFfiVersion = providers.gradleProperty("florestaFfiVersion")
    .getOrElse(libs.versions.florestaFfi.get())
val florestaFfi = "io.github.jvsena42:floresta-mandacaru-ffi:$florestaFfiVersion"

if (florestaFfiLocal &&
    gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
) {
    throw GradleException("-PflorestaFfiLocal is for development builds; release builds use the pinned library.")
}

/** The AAR of one io.github.jvsena42 module, from the classpath that is packaged. */
fun packagedAar(module: String) = configurations.named("releaseRuntimeClasspath").map { classpath ->
    classpath.incoming.artifactView {
        attributes { attribute(Attribute.of("artifactType", String::class.java), "aar") }
        componentFilter {
            it is ModuleComponentIdentifier && it.group == "io.github.jvsena42" && it.module == module
        }
    }.files
}

val verifyFlorestaFfi = tasks.register<VerifyNativeLibrary>("verifyFlorestaFfi") {
    description = "Checks the .so files in the packaged native node library against gradle/floresta-ffi.sha256."
    aar.from(packagedAar("floresta-mandacaru-ffi"))
    expectedFileName.set("floresta-mandacaru-ffi-$florestaFfiVersion.aar")
    pins.set(rootProject.layout.projectDirectory.file("gradle/floresta-ffi.sha256"))
    report.set(layout.buildDirectory.file("floresta-ffi/verified.sha256"))
}

// Every release build verifies, even in local mode: a local library then only
// goes into a release if its .so files equal the pinned ones. The task-name
// check above just fails earlier with a clearer message; it does not catch
// abbreviations such as `aR` or aggregate tasks such as `build`.
val verifiedBefore = if (florestaFfiLocal) "preReleaseBuild" else "preBuild"
tasks.configureEach { if (name == verifiedBefore) dependsOn(verifyFlorestaFfi) }

val verifyPubkyCoreFfi = tasks.register<VerifyNativeLibrary>("verifyPubkyCoreFfi") {
    description = "Checks the .so files in the packaged Pubky library against gradle/pubky-core-ffi.sha256."
    aar.from(packagedAar("pubky-core-ffi-android"))
    expectedFileName.set("pubky-core-ffi-android-${libs.versions.pubkyCoreFfi.get()}.aar")
    pins.set(rootProject.layout.projectDirectory.file("gradle/pubky-core-ffi.sha256"))
    report.set(layout.buildDirectory.file("pubky-core-ffi/verified.sha256"))
}
tasks.configureEach { if (name == "preBuild") dependsOn(verifyPubkyCoreFfi) }

dependencies {
    detektPlugins(libs.detekt.compose.rules)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.compose.navigation)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.gson)
    implementation(libs.jna) { artifact { type = "aar" } }
    // Not transitive: the library needs nothing beyond what the app declares.
    implementation(florestaFfi) { isTransitive = false }
    implementation(libs.pubky.core.ffi.android) { isTransitive = false }
    implementation(libs.pubky.core.ffi.kotlin) { isTransitive = false }
    implementation(libs.rustls.platform.verifier) { isTransitive = false }

    implementation(libs.okhttp)
    implementation(libs.maxmind.db)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)

    implementation(libs.hummingbird)
    implementation(libs.bdk.android)

    implementation(project.dependencies.platform(libs.koin.bom))
    implementation(libs.koin.core)
    implementation(libs.koin.viewmodel)
    implementation(libs.koin.compose)
    implementation(libs.koin.android)
    implementation(libs.androidx.compose.material.icons.extended)

    testImplementation(libs.junit)
    testImplementation(libs.koin.test)
    testImplementation(libs.org.json)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockito.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}