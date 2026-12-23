plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 제공된 1.0.122 APK와 같은 앱을 업데이트할 수 있도록 모든 빌드 번호는 최소 123으로 둔다.
val requestedRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()?.takeIf { it > 0 } ?: 123
val ciRunNumber = maxOf(123, requestedRunNumber)
val ciRunAttempt = System.getenv("GITHUB_RUN_ATTEMPT")?.toIntOrNull()?.takeIf { it > 0 } ?: 1

// 고정 서명 키: Gradle 프로퍼티(-PkkabiSigning...) 또는 환경변수에서 읽는다.
// 값이 없으면 비워 두고, 아래에서 기존처럼 debug 서명(자동 생성 키)으로 빌드한다.
fun signingValue(propertyName: String, envName: String): String? =
    (providers.gradleProperty(propertyName).orNull ?: System.getenv(envName))
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

val fixedSigningStorePath = signingValue("kkabiSigningStoreFile", "ANDROID_KEYSTORE_PATH")
val fixedSigningStorePassword = signingValue("kkabiSigningStorePassword", "ANDROID_KEYSTORE_PASSWORD")
val fixedSigningKeyAlias = signingValue("kkabiSigningKeyAlias", "ANDROID_KEY_ALIAS")
val fixedSigningKeyPassword = signingValue("kkabiSigningKeyPassword", "ANDROID_KEY_PASSWORD")
val useFixedSigning = fixedSigningStorePath != null &&
    File(fixedSigningStorePath).isFile &&
    fixedSigningStorePassword != null &&
    fixedSigningKeyAlias != null

android {
    namespace = "com.kkabi.comicviewer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kkabi.comicviewer"
        minSdk = 26
        targetSdk = 35
        // 같은 키로 서명하면 versionCode만 크면 기존 앱 위에 덮어 설치된다.
        versionCode = ciRunNumber
        versionName = "1.0.$ciRunNumber" + if (ciRunAttempt > 1) ".$ciRunAttempt" else ""
        // 경량 빌드: 채팅 첨부 용량 제한 대응 — arm64-v8a 전용으로 줄인다(ML Kit .so 4 ABI → 1 ABI).
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (useFixedSigning) {
            create("kkabi") {
                storeFile = File(fixedSigningStorePath!!)
                storePassword = fixedSigningStorePassword
                keyAlias = fixedSigningKeyAlias
                keyPassword = fixedSigningKeyPassword ?: fixedSigningStorePassword
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        debug {
            // 고정 키가 준비돼 있으면 debug 빌드도 그 키로 서명한다.
            if (useFixedSigning) {
                signingConfig = signingConfigs.getByName("kkabi")
            }
        }
        release {
            // P2-3: R8 축소·난독화 + 리소스 축소. keep 규칙은 proguard-rules.pro 참고.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (useFixedSigning) {
                signingConfig = signingConfigs.getByName("kkabi")
            }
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
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // P2-3: Android 15 16KB 페이지 기기 호환 — .so를 무압축(STORED)으로 담고 16KB 정렬한다.
        // ABI는 arm64-v8a 전용(defaultConfig.ndk.abiFilters)으로만 담는다.
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    // Compose (BOM으로 ui/material3/foundation 버전을 한 번에 맞춘다)
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // 코어: HTML 수집/파싱과 이미지 로딩
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.17.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // 이어보기 위치 저장
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // 일본어 만화 OCR·한국어 온디바이스 번역(ML Kit) — OCR 모델은 앱에 포함(번들), 번역 모델은 필요할 때 내려받는다.
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
