import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pixel Watch のタイル（配車更新ボタンと結果）。取得そのものはスマホのアプリが行い、
// ここはボタンを押したことをスマホへ伝え、返ってきた結果を表示するだけ。
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "io.github.ryoko15.shukkinalarm.wear"
    compileSdk = 36

    defaultConfig {
        // スマホのアプリと同じにする。Data Layer は、同じパッケージ名・同じ署名の
        // アプリどうしでしか話せない。
        applicationId = "io.github.ryoko15.shukkinalarm.sample"
        // Wear OS 3 以上（Pixel Watch は最初から Wear OS 3.5）
        minSdk = 30
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

dependencies {
    implementation(libs.androidx.wear.tiles)
    implementation(libs.androidx.wear.protolayout)
    implementation(libs.androidx.wear.protolayout.material)
    implementation(libs.androidx.concurrent.futures.ktx)
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)
}
