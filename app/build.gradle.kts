import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

abstract class GenerateSettings : Exec() {
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty
}

abstract class GenerateA13ReleaseProvenance : DefaultTask() {
    @get:Input abstract val sourceCommit: Property<String>
    @get:Input abstract val versionName: Property<String>
    @get:Input abstract val versionCode: Property<Int>
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val sha = sourceCommit.get()
        check(sha.matches(Regex("[0-9a-f]{40}"))) { "A13 provenance requires a full source SHA" }
        val folder = outputDirectory.get().asFile
        folder.mkdirs()
        folder.resolve("build-provenance.properties").writeText(
            "sourceCommit=$sha\nversionName=${versionName.get()}\nversionCode=${versionCode.get()}\n" +
                "buildType=release\napplicationId=tv.withaibuild.customiuizer.r13\n",
            Charsets.US_ASCII
        )
    }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    compilerOptions {
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_5)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_5)
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_27)
    }
}

val officialRelease = providers.gradleProperty("officialRelease").orNull == "true"

val keystorePropertiesPath =
    providers.gradleProperty("customiuizerA13KeystoreProperties").orNull
        ?: providers.environmentVariable("CUSTOMIUIZER_A13_KEYSTORE_PROPERTIES").orNull

val keystorePropertiesFile = keystorePropertiesPath?.let(::file)
val keystoreProperties = Properties()
val hasReleaseSigning = if (officialRelease && keystorePropertiesFile != null && keystorePropertiesFile.isFile) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
    listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all { key ->
        keystoreProperties.getProperty(key).isNullOrEmpty().not()
    }
} else {
    false
}

val lastVersion = 148
val lastVersionName = "r2701.1"
val releaseSourceSha = providers.gradleProperty("releaseSourceSha").orElse("")
if (officialRelease) {
    check(hasReleaseSigning) { "Official A13 build requires complete external signing properties" }
    check(releaseSourceSha.get().matches(Regex("[0-9a-f]{40}"))) {
        "Official A13 build requires the full verified releaseSourceSha"
    }
}
val supportedLocales = setOf(
    "ru-rRU",
    "zh-rCN",
    "zh-rTW",
    "ja-rJP",
    "vi-rVN",
    "cs-rCZ",
    "pt-rBR",
    "tr-rTR",
    "es-rES",
    "ar"
)

android {
    namespace = "tv.withaibuild.customiuizer"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    // Keep the pinned SDK package aligned with tools/ci_install_android_sdk.sh.
    buildToolsVersion = "37.0.0"

    signingConfigs {
        create("v2") {
            if (hasReleaseSigning) {
                storeType = "PKCS12"
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
            enableV1Signing = false
            enableV2Signing = true
        }
    }

    defaultConfig {
        applicationId = "tv.withaibuild.customiuizer.r13"
        minSdk = 33
        //noinspection OldTargetApi,ExpiredTargetSdkVersion
        targetSdk = 34
        versionCode = lastVersion
        versionName = lastVersionName
        val buildTimeProp = (findProperty("buildTime") as? String)?.toLongOrNull() ?: 0L
        buildConfigField("long", "BUILD_TIME", "${buildTimeProp}L")
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        val release = getByName("release")
        val develop = create("develop") { versionNameSuffix = "-develop" }
        for (optimized in listOf(release, develop)) {
            optimized.isDebuggable = false
            optimized.isMinifyEnabled = true
            optimized.isShrinkResources = true
            optimized.isCrunchPngs = true
            optimized.proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Inspection artifacts must never inherit the production certificate.
        if (hasReleaseSigning) release.signingConfig = signingConfigs.getByName("v2")

        getByName("debug") {
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false
            versionNameSuffix = "-debug"
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    packaging {
        resources {
            merges += "META-INF/xposed/*"
            excludes += setOf(
                "META-INF/*.kotlin_module",
                "META-INF/androidx.*.version",
                "**.kotlin_builtins",
                "**.kotlin_metadata"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_27
        targetCompatibility = JavaVersion.VERSION_27
    }
    java {
        toolchain {
            languageVersion = JavaLanguageVersion.of(27)
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        // Supported translations intentionally fall back to the base strings when incomplete.
        warning += "MissingTranslation"
    }
    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
            all {
                it.jvmArgs("--illegal-final-field-mutation=deny",
                    "--enable-native-access=ALL-UNNAMED",
                    "--add-opens=java.base/java.lang=ALL-UNNAMED",
                    "--add-opens=java.base/java.util=ALL-UNNAMED")
            }
        }
    }
}

val generateSettings = tasks.register<GenerateSettings>("generateSettings") {
    workingDir(rootDir)
    inputs.files(rootProject.file("tools/generate_settings.py"), rootProject.file("tools/check_settings_coverage.py"),
        file("src/main/java/tv/withaibuild/customiuizer/SettingsPages.kt"),
        file("src/main/res/values/arrays.xml"), fileTree("src/main/res/xml") { include("prefs*.xml") }).withPathSensitivity(PathSensitivity.RELATIVE)
    outputDirectory.set(layout.buildDirectory.dir("generated/source/settings"))
    commandLine(providers.environmentVariable("PYTHON").orElse("python").get(), "-m", "tools.generate_settings",
        outputDirectory.get().asFile.relativeTo(rootDir).invariantSeparatorsPath)
}

androidComponents {
    onVariants(selector().all()) { variant ->
        variant.sources.kotlin!!.addGeneratedSourceDirectory(generateSettings, GenerateSettings::outputDirectory)
        variant.androidResources.localeFilters.addAll(supportedLocales)
        variant.outputs.forEach { output ->
            val suffix = when (variant.name) {
                "debug" -> "-debug"
                "develop" -> "-develop"
                else -> ""
            }
            output.outputFileName.set("CustoMIUIzer-A13-$lastVersionName$suffix.apk")
        }
    }
}

// The full commit is part of the signed APK, independently checked at promotion.
// Ordinary unsigned CI neither reads signing properties nor generates this asset.
val provenanceDirectory = layout.buildDirectory.dir("generated/a13ReleaseProvenance")
val generateReleaseProvenance = tasks.register<GenerateA13ReleaseProvenance>("generateA13ReleaseProvenance") {
    sourceCommit.set(releaseSourceSha)
    versionName.set(lastVersionName)
    versionCode.set(lastVersion)
    outputDirectory.set(provenanceDirectory)
}
if (officialRelease) {
    androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
        checkNotNull(variant.sources.assets).addGeneratedSourceDirectory(
            generateReleaseProvenance, GenerateA13ReleaseProvenance::outputDirectory
        )
    }
}

val signingRequiredTasks = setOf(
    "assembleRelease",
    "bundleRelease",
    "packageRelease",
    "packageReleaseBundle",
    "packageReleaseUniversalApk",
    "signReleaseBundle"
)
val signingConfigurationPath = keystorePropertiesPath ?: "(not configured)"

tasks.configureEach {
    if (!hasReleaseSigning && name in signingRequiredTasks) {
        val signingFailureMessage =
            "Formal release packaging requires the A13 signing configuration. " +
                "Set the Gradle property 'customiuizerA13KeystoreProperties' or the " +
                "environment variable 'CUSTOMIUIZER_A13_KEYSTORE_PROPERTIES' to a " +
                "properties file containing storeFile, storePassword, keyAlias, and keyPassword. " +
                "Configured path: $signingConfigurationPath. " +
                "Use the unsigned develop variant for inspection."
        doFirst {
            throw GradleException(signingFailureMessage)
        }
    }
}

dependencies {
    compileOnly(files("lib/miuisystem.jar"))
    compileOnly(files("lib/framework.jar"))
    compileOnly(libs.libxposed.api)

    implementation(libs.libxposed.service)
    implementation(platform(libs.kotlin.bom))
    implementation(libs.kotlin.stdlib)
    implementation(libs.commons.lang3)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.preference)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.palette)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.fragment)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.test.manifest)
    testImplementation(libs.libxposed.api)

    constraints {
        testImplementation(libs.host.guava)
        testImplementation(libs.host.bcprov)
        // AGP resolves lint's host dependencies separately from the buildscript.
        listOf("asm", "asm-tree", "asm-commons", "asm-analysis", "asm-util").forEach { module ->
            add("androidLintTool", "org.ow2.asm:$module:${libs.versions.lint.asm.get()}") {
                because("Lint silently skips JVM 27 classes with ASM 9.9")
            }
        }
        listOf(libs.host.guava, libs.commons.lang3, libs.host.bcprov, libs.host.bcpkix,
            libs.host.bcutil, libs.host.httpclient).forEach {
            add("androidLintTool", it) {
                because("Keep lint's host dependencies on the patched build-tool versions")
            }
        }
    }
}
