import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.ryoko15.shukkinalarm"
    compileSdk = 36

    defaultConfig {
        // 公開版は識別名を分けてある。元のアプリと同じ端末に並べて入れても、上書きし合わない
        applicationId = "io.github.ryoko15.shukkinalarm.sample"
        // 33 so USE_EXACT_ALARM is always available and the pre-Tiramisu
        // permission branches disappear. Pixel 8a shipped with Android 14.
        minSdk = 33
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// cp932 console guard: force UTF-8 for every compilation unit.
tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)

    // Fetching tomorrow's shift (portal/): the tap hands the work to WorkManager.
    // In this public version the roster comes from SampleDutySource (fictional data).
    implementation(libs.androidx.work.runtime.ktx)

    // The Pixel Watch tile asks for a fetch and receives the result over the
    // Wearable Data Layer (wear/ is the watch side).
    implementation(libs.play.services.wearable)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
}
