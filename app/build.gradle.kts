plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.offlinetranslator.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.offlinetranslator.app"
        minSdk = 26
        targetSdk = 36
        // R63：CI 传按打包时间递增的版本号（2025-01-01 起的分钟数），App 内更新据此判断新旧、系统也不会当成降级；本地/测试包为 1
        versionCode = (System.getenv("APP_VERSION_CODE") ?: "").toIntOrNull() ?: 1
        // 版本号带提交号（CI 传 APP_BUILD_SHA），设置页“版本”和闪退记录里能看出手机装的是哪个提交
        val buildSha = (System.getenv("APP_BUILD_SHA") ?: "").take(7)
        versionName = if (buildSha.isNotEmpty()) "0.1.0-$buildSha" else "0.1.0-dev"

        // R71：“上传诊断数据”一键上传用。凭据由 CI 从仓库密钥 DIAG_UPLOAD_TOKEN 注入（只能往私有收件箱仓库写文件），
        // 异或混淆后放进包里，免得安装包里出现明文；没有密钥时为空，App 只提供“分享诊断包”
        val diagMask = "ot-diag-mask-v1"
        val diagUp = (System.getenv("DIAG_UPLOAD_TOKEN") ?: "").trim().toByteArray()
            .mapIndexed { i, b -> "%02x".format((b.toInt() xor diagMask[i % diagMask.length].code) and 0xff) }.joinToString("")
        buildConfigField("String", "DIAG_UP", "\"$diagUp\"")
        buildConfigField("String", "DIAG_REPO", "\"${System.getenv("DIAG_REPO") ?: ""}\"")

        // 默认只打 64 位 ARM（真机）；模拟器测试时用 -Pabis=x86_64
        val abis = (project.findProperty("abis") as String?)?.split(",") ?: listOf("arm64-v8a")
        ndk {
            abiFilters += abis
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DANDROID_STL=c++_shared",
                    // 审查 P1（R43 的 K2）：自编原生库按 16 KB 页对齐（安卓 15 起有 16 KB 页的机器；上架截止 2027-02-01）
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                )
                cppFlags += listOf("-std=c++17")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    // R63：固定签名。CI 从加密存档解出同一把密钥（scripts/ci/signing_key.sh），每个包签名都一样，新包能直接覆盖安装、模型不用重下；
    // 没有密钥时（本地、外部 PR）退回调试签名
    val fixedKeystore = System.getenv("APP_SIGNING_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (fixedKeystore != null) {
            create("fixed") {
                storeFile = fixedKeystore
                storeType = "PKCS12"
                storePassword = System.getenv("APP_SIGNING_PASS")
                keyAlias = "app"
                keyPassword = System.getenv("APP_SIGNING_PASS")
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            // 原生代码始终按 Release 优化编译，否则翻译会非常慢
            externalNativeBuild { cmake { arguments += "-DCMAKE_BUILD_TYPE=Release" } }
        }
        release {
            // R66 流畅度：开 R8 代码优化（Compose 官方要求发布包必须开，不开时界面明显慢）；
            // 只优化不改名字（proguard-rules.pro 里 -dontobfuscate），JNI 按名字找的类和回调都保留
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 有固定签名就用固定签名；否则用调试签名打包，方便直接安装试用
            signingConfig = if (fixedKeystore != null) signingConfigs.getByName("fixed") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // sherpa-onnx 与本项目都使用 libc++_shared.so，保留一份即可
            pickFirsts += "**/libc++_shared.so"
            useLegacyPackaging = true
        }
        resources {
            // 日文读音的 Kuromoji 两个包各带一份同名说明文件，留一份即可（许可原文保留）
            pickFirsts += listOf("META-INF/CONTRIBUTORS.md", "META-INF/LICENSE.md", "META-INF/NOTICE.md")
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // R66：试过升 Compose 1.11（BOM 2026.06.01）：编译过，但防闪烁测试“灰字变正式”第 4 帧亮度掉 1.3%（门槛 1%），
    // 原因没查清前先留在 1.7，下一轮带逐帧日志再试。1.12 起要 AGP 9.1 + compileSdk 37
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    // R66（D-003S）：直接装 APK（不经应用商店）时也把 app/src/main/baseline-prof.txt 交给系统，启动和第一次开各页少走解释执行
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // 拍照翻译实时取景（E10）：取景预览 + 分析帧
    val camerax = "1.4.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 日文读音（译文下面附读音，12-31）：Kuromoji 分词词典约 13 MB，只在开着附读音、语言里有日语时才加载
    implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    // 双机对话（R105）的二维码：只用纯 Java 的编码部分，约 500KB，不带扫码相机
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    // 界面逐帧测试（防闪烁回归，见 androidTest/StreamingFlickerTest）
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test.ext:junit-ktx:1.2.1")
    // 安卓自带 org.json，本地单元测试需要真实实现
    testImplementation("org.json:json:20240303")
}
