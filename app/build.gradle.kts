import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) {
        f.inputStream().use { load(it) }
    }
}
val amapApiKey: String = localProps.getProperty("AMAP_API_KEY", "").trim()

fun readSigningProp(key: String): String =
    localProps.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(key)?.trim().orEmpty()

val releaseStoreFilePath: String = readSigningProp("RELEASE_STORE_FILE")
val releaseStorePassword: String = readSigningProp("RELEASE_STORE_PASSWORD")
val releaseKeyAlias: String = readSigningProp("RELEASE_KEY_ALIAS")
val releaseKeyPassword: String = readSigningProp("RELEASE_KEY_PASSWORD")
val hasReleaseSigning: Boolean =
    releaseStoreFilePath.isNotEmpty() &&
        releaseStorePassword.isNotEmpty() &&
        releaseKeyAlias.isNotEmpty() &&
        releaseKeyPassword.isNotEmpty() &&
        file(releaseStoreFilePath).exists()

android {
    namespace = "com.personal.lingdong"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.personal.lingdong"
        minSdk = 29
        targetSdk = 35
        versionCode = 14
        versionName = "1.5.3"

        ndk {
            // 仅保留主流 64 位 ARM 架构，剔除高德地图 x86/x86_64/armeabi-v7a 冗余 so，显著减小安装包体积
            abiFilters += "arm64-v8a"
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        manifestPlaceholders["AMAP_API_KEY"] = amapApiKey
        buildConfigField("String", "AMAP_API_KEY", "\"$amapApiKey\"")

        // 可选：78 帧 / 85 帧 BLE 互操作 AES 协议常量（不硬编码进开源仓库；构建期从 local.properties 或环境变量注入并做轻量字节异或混淆，避免明文字符串直出 DEX 常量池）
        listOf(
            "PROTOCOL_78_KEY",
            "PROTOCOL_85_BB",
            "PROTOCOL_85_JW",
            "PROTOCOL_85_JD",
            "PROTOCOL_85_AX",
            "PROTOCOL_85_HJ",
            "PROTOCOL_85_XL",
            "PROTOCOL_85_YY"
        ).forEach { keyName ->
            val hex = readSigningProp(keyName).replace("\"", "").trim()
            val validHex = hex.length == 32 && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            val expr = if (validHex) {
                val seed = keyName.hashCode()
                val encodedBytes = (0 until 16).map { idx ->
                    val raw = hex.substring(idx * 2, idx * 2 + 2).toInt(16)
                    val mask = ((seed + idx * 31) xor 0x5A) and 0xFF
                    (raw xor mask).toByte()
                }
                "new byte[]{${encodedBytes.joinToString(",") { "(byte)$it" }}}"
            } else {
                "new byte[0]"
            }
            buildConfigField("byte[]", "${keyName}_ENC", expr)
        }
    }

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseStoreFilePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.security.crypto)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.paho.mqttv3)
    implementation(libs.coil.compose)
    implementation(libs.amap.map3d)
    implementation(libs.amap.search)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.ui.tooling)
}
