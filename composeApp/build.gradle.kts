import java.util.Properties
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.androidApplication)
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    jvm("desktop") {
        @Suppress("OPT_IN_USAGE")
        mainRun {
            mainClass.set("com.furcord.MainKt")
        }
    }

    targets.withType<org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget>().configureEach {
        compilations.all {
            compileTaskProvider.configure {
                compilerOptions {
                    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
                }
            }
        }
    }

    sourceSets {
        val desktopMain by getting
        val androidMain by getting

        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material)   // LinkPreview M2 Text/Icon kullanıyor (masaüstünde currentOs ile geliyordu)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.androidx.lifecycle.runtime.compose)
            implementation(libs.kotlinx.serialization.json)

            // ── Opus ses codec (saf Java) ──────────────────────────────────
            implementation("io.github.jaredmdobson:concentus:1.0.2")
        }

        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
            implementation(libs.kotlinx.coroutines.android)

            // ── Mobil linkten video/MP3 indirme + medya işleme (yt-dlp + ffmpeg Android portu) ──
            implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
            implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
        }

        desktopMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)

             // ── Windows görev çubuğu entegrasyonu (pil göstergesi) ─────────
            implementation("net.java.dev.jna:jna-platform:5.14.0")

            // ── WebRTC (Google libwebrtc via JNI) ─────────────────────────
            implementation(libs.webrtc.java)
            runtimeOnly("dev.onvoid.webrtc:webrtc-java:0.8.0:windows-x86_64")

            // ── LiveKit Access Token (JWT) ─────────────────────────────────
            implementation(libs.jjwt.api)
            runtimeOnly(libs.jjwt.impl)
            runtimeOnly(libs.jjwt.jackson)

            // ── LiveKit Signaling (WebSocket) ─────────────────────────────
            implementation(libs.okhttp)
            // NOT: protobuf-java kaldırıldı — LiveKitProto.kt kendi hand-crafted codec'ini kullanıyor
        }
    }
}

// Yerel derlemelerde (masaüstü + Android) ortam değişkeni yoksa kök local.properties okunur (git'e girmez).
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun cfg(prop: String, env: String): String =
    (providers.gradleProperty(prop).orElse(providers.environmentVariable(env)).orNull
        ?: localProps.getProperty(prop) ?: "").trim()

compose.desktop {
    application {
        mainClass = "com.furcord.MainKt"

        val relayHost          = cfg("furcordRelayHost", "FURCORD_RELAY_HOST").takeIf { it.isNotEmpty() }
        val relayPort          = cfg("furcordRelayPort", "FURCORD_RELAY_PORT").toIntOrNull()
        val googleClientId     = cfg("furcordGoogleClientId", "FURCORD_GOOGLE_CLIENT_ID").takeIf { it.isNotEmpty() }
        val googleClientSecret = cfg("furcordGoogleClientSecret", "FURCORD_GOOGLE_CLIENT_SECRET").takeIf { it.isNotEmpty() }
        val livekitUrl         = cfg("livekitUrl", "LIVEKIT_URL").takeIf { it.isNotEmpty() }
        val livekitApiKey      = cfg("livekitApiKey", "LIVEKIT_API_KEY").takeIf { it.isNotEmpty() }
        val livekitApiSecret   = cfg("livekitApiSecret", "LIVEKIT_API_SECRET").takeIf { it.isNotEmpty() }

        val appJvmArgs = mutableListOf(
            "-Xmx512m",
            "-Dskiko.renderApi=SOFTWARE",
            // Java2D'nin Direct3D hattı açılışta ekran kartını (NVIDIA) uyandırmasın
            "-Dsun.java2d.d3d=false",
            "-Dsun.java2d.noddraw=true",
        )
        if (!relayHost.isNullOrEmpty() && relayPort != null) {
            appJvmArgs += "-Dfurcord.relay.host=$relayHost"
            appJvmArgs += "-Dfurcord.relay.port=$relayPort"
        }
        if (!googleClientId.isNullOrEmpty()) {
            appJvmArgs += "-Dfurcord.google.clientId=$googleClientId"
        }
        if (!googleClientSecret.isNullOrEmpty()) {
            appJvmArgs += "-Dfurcord.google.clientSecret=$googleClientSecret"
        }
        if (!livekitUrl.isNullOrEmpty()) {
            appJvmArgs += "-Dfurcord.livekit.url=$livekitUrl"
        }
        if (!livekitApiKey.isNullOrEmpty()) {
            appJvmArgs += "-Dfurcord.livekit.apiKey=$livekitApiKey"
        }
        if (!livekitApiSecret.isNullOrEmpty()) {
            appJvmArgs += "-Dfurcord.livekit.apiSecret=$livekitApiSecret"
        }

        jvmArgs(*appJvmArgs.toTypedArray())

        nativeDistributions {
            val appVersionRaw = providers.gradleProperty("appVersion")
                .orElse(providers.environmentVariable("APP_VERSION"))
                .orElse("1.0.0")
                .get()

            val winVersionParts = appVersionRaw
                .split(".")
                .map { it.filter(Char::isDigit) }
                .mapNotNull { it.toIntOrNull() }

            val winMajor = winVersionParts.getOrElse(0) { 1 }.coerceIn(0, 255)
            val winMinor = winVersionParts.getOrElse(1) { 0 }.coerceIn(0, 255)
            val winBuild = winVersionParts.getOrElse(2) { 0 }.coerceIn(0, 65535)
            val windowsPackageVersion = "$winMajor.$winMinor.$winBuild"

            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Furcord"
            packageVersion = windowsPackageVersion
            description = "Furcord Voice Chat"
            includeAllModules = true
            val localJavaHome = "C:\\jdk21_temp\\jdk-21.0.7+6"
            if (file(localJavaHome).exists()) {
                javaHome = localJavaHome
            }

            windows {
                packageVersion = windowsPackageVersion
                msiPackageVersion = windowsPackageVersion
                exePackageVersion = windowsPackageVersion
                menuGroup = "Furcord"
                upgradeUuid = "a1b2c3d4-e5f6-7890-abcd-ef1234567890"
                perUserInstall = true
                shortcut = true
                iconFile.set(project.file("src/desktopMain/resources/furcord.ico"))
            }
        }
    }
}


// ───────────────────────── Android ─────────────────────────
val appVersionName: String = providers.gradleProperty("appVersion")
    .orElse(providers.environmentVariable("APP_VERSION"))
    .orElse("1.0.0").get()

// 1.0.89 -> 10089, 1.2.3 -> 10203 (monotonic: major*10000 + minor*100 + patch)
val appVersionCode: Int = appVersionName.split(".")
    .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    .let { p -> p.getOrElse(0) { 1 } * 10000 + p.getOrElse(1) { 0 }.coerceAtMost(99) * 100 + p.getOrElse(2) { 0 }.coerceAtMost(99) }

android {
    namespace = "com.furcord"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.furcord.app"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        ndk {
            // Tüm gerçek Android telefon ve tabletler (64-bit + 32-bit ARM); emülatör x86_64 çıkarılarak APK ~52 MB küçültülür
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        fun str(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        buildConfigField("String", "GOOGLE_CLIENT_ID", str(cfg("furcordGoogleClientId", "FURCORD_GOOGLE_CLIENT_ID")))
        buildConfigField("String", "GOOGLE_CLIENT_SECRET", str(cfg("furcordGoogleClientSecret", "FURCORD_GOOGLE_CLIENT_SECRET")))
        buildConfigField("String", "LIVEKIT_URL", str(cfg("livekitUrl", "LIVEKIT_URL")))
        buildConfigField("String", "LIVEKIT_API_KEY", str(cfg("livekitApiKey", "LIVEKIT_API_KEY")))
        buildConfigField("String", "LIVEKIT_API_SECRET", str(cfg("livekitApiSecret", "LIVEKIT_API_SECRET")))
        buildConfigField("String", "RELAY_HOST", str(cfg("furcordRelayHost", "FURCORD_RELAY_HOST")))
        buildConfigField("String", "RELAY_PORT", str(cfg("furcordRelayPort", "FURCORD_RELAY_PORT")))
    }

    // APK imzası: her sürüm AYNI anahtarla imzalanmalı (yoksa telefonda güncelleme "paket çakışıyor" der).
    // Yerelde local.properties, CI'da ortam değişkenleri (GitHub secrets) kullanılır.
    val ksPath = cfg("furcordKeystorePath", "FURCORD_KEYSTORE_PATH")
    val ksFile = ksPath.takeIf { it.isNotEmpty() }?.let { rootProject.file(it) }?.takeIf { it.exists() }
    signingConfigs {
        create("release") {
            if (ksFile != null) {
                storeFile     = ksFile
                storePassword = cfg("furcordKeystorePassword", "FURCORD_KEYSTORE_PASSWORD")
                keyAlias      = cfg("furcordKeyAlias", "FURCORD_KEY_ALIAS").ifEmpty { "furcord" }
                keyPassword   = cfg("furcordKeyPassword", "FURCORD_KEY_PASSWORD")
                    .ifEmpty { cfg("furcordKeystorePassword", "FURCORD_KEYSTORE_PASSWORD") }
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false   // REST/JSON elle ayrıştırılıyor; küçültme riskli
            // Anahtar yoksa debug anahtarıyla imzala (kurulabilir APK yine çıksın)
            signingConfig = if (ksFile != null) signingConfigs.getByName("release")
                            else signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/INDEX.LIST", "META-INF/DEPENDENCIES")
    }

    sourceSets["main"].manifest.srcFile("src/androidMain/AndroidManifest.xml")
    sourceSets["main"].res.srcDirs("src/androidMain/res")
}
