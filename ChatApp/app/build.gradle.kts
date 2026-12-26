plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
    id("com.google.devtools.ksp")
    id("app.cash.paparazzi")
}

android {
    namespace = "com.creatix.chatapp"
    compileSdk = 35

    // توقيع ثابت في CI: لو GitHub Actions فكّ تشفير release.keystore من السيكرتس،
    // الـ APK بيتوقّع بيه فيفضل الـ SHA-1 ثابت من بناء للتاني. لو الملف مش موجود
    // (السيكرتس مش متظبطة لسه) بنكمل بمفتاح الديباج العادي — ومفيش حاجة بتبوظ.
    val ciKeystoreFile = project.file("release.keystore")
    val hasCiKeystore = ciKeystoreFile.exists()

    signingConfigs {
        if (hasCiKeystore) {
            create("ci") {
                storeFile = ciKeystoreFile
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    defaultConfig {
        applicationId = "com.creatix.chatapp"
        minSdk = 26
        targetSdk = 35
        versionCode = 98
        versionName = "2.97"

        ndk {
            // مكتبة المكالمات بتيجي لكل المعالجات؛ بنسيب ARM بس (تليفونات حقيقية)
            // عشان حجم الـ APK ميطلعش كبير من غير داعي
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildTypes {
        debug {
            if (hasCiKeystore) {
                signingConfig = signingConfigs.getByName("ci")
            }
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        // libsignal-android محتاج desugaring للمكتبات الأساسية (java.time وأصحابه) على minSdk 26
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        // مطلوب لفحص libsignal في وضع الـ debug (بيبني BuildConfig.DEBUG)
        buildConfig = true
    }

    // مكتبة سيجنال بتيجي بمكتبات أصلية لسطح المكتب كمان، وبنشيلها من الـ APK
    packaging {
        resources {
            excludes += setOf("libsignal_jni*.dylib", "signal_jni*.dll")
        }
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    testImplementation("junit:junit:4.13.2")
    // Jetpack Compose
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-process:2.8.2")
    implementation("androidx.navigation:navigation-compose:2.8.0")

    // Firebase
    implementation(platform("com.google.firebase:firebase-bom:33.1.1"))
    implementation("com.google.firebase:firebase-auth-ktx")
    implementation("com.google.firebase:firebase-firestore-ktx")
    implementation("com.google.firebase:firebase-messaging-ktx")
    implementation("com.google.firebase:firebase-storage-ktx")
    implementation("com.google.firebase:firebase-database-ktx")

    // Google Sign-In (تسجيل حساب جوجل لصلاحية النسخ الاحتياطي على Drive)
    implementation("com.google.android.gms:play-services-auth:20.7.0")

    // Coroutines
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    // Firebase AI Logic (Gemini Developer API) — مساعد Gemini في شاشة الـ AI
    implementation("com.google.firebase:firebase-ai:16.0.0")

    // مكتبة تشفير سيجنال (libsignal) — مرحلة تجربة: بتتحمّل وبتتفحص بس، مفيش رسالة بتعدي منها
    implementation("org.signal:libsignal-android:0.110.0")
    implementation("org.signal:libsignal-client:0.110.0")

    // Room (SQLite) - الكاش المحلي للرسايل
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")

    // Coil
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("io.coil-kt:coil-gif:2.6.0")
    implementation("com.google.guava:guava:33.2.1-android")

    // Agora RTC (مكالمات صوت وفيديو) — النسخة الخفيفة من غير إضافات الصوت/الصورة الإضافية
    implementation("io.agora.rtc:lite-sdk:4.7.0")
    implementation("com.google.zxing:core:3.5.3")

    // Media3 (لتشغيل الفيديو جوه التطبيق)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    // Media3 OkHttp: نقل ملفات الـ Worker الموثوقة (نفس إصدار Media3 ونفس OkHttp اللي في المشروع)
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    // Media3 Transformer (ضغط الفيديو والصوت على الجهاز قبل الرفع)
    implementation("androidx.media3:media3-transformer:1.4.1")
    implementation("androidx.media3:media3-effect:1.4.1")

    // قص خلفية الملصقات (شغل على الجهاز، مجاني)
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
}
configurations.all {
    resolutionStrategy {
        force("com.google.guava:guava:33.2.1-android")
    }
}
