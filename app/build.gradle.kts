// fork: JonyMap 基线 = jony-field-camera 0.8.13(73) / 9653af7（docs 封板提交），2026-12-18 R58 分叉 / R59 修订；账本 R 号独立（本仓从 R1 起）。
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// 本地密钥（不入库）：local.properties 里的 TIANDITU_DEFAULT_KEY
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val tiandituDefaultKey: String = localProps.getProperty("TIANDITU_DEFAULT_KEY") ?: ""

android {
    namespace = "com.example.xiaofucamera"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.jony.map"
        minSdk = 24
        targetSdk = 34
        versionCode = 6
        versionName = "1.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        // 内置天地图 tk：设置页留空时使用它（逆地理编码 + 影像底图共用）
        buildConfigField("String", "TIANDITU_DEFAULT_KEY", "\"$tiandituDefaultKey\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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

    kotlinOptions {
        jvmTarget = "11"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.camera.core.ExperimentalGetImage",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi"
        )
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            // androidx ExifInterface 在 JVM 单测里用 android.util.Log 等框架类打点；
            // 默认这些调用会抛 "not mocked"。置 true 后 Log 静默返回默认值，
            // ExifInterface 的读写逻辑（纯 Java）就能在单测里真实跑起来——
            // 代价是其它未 mock 的框架调用也会静默通过，新增依赖框架行为的
            // 单测时要留意别让真 bug 被吞。
            isReturnDefaultValues = true
        }
        unitTests.all {
            // r56 的 JVM 预赛（1 万图斑 KML 解析 + 双索引）需要真实堆：
            // 解析 99.8MB / 240 万顶点约 209MB，加两套索引约 300MB，
            // 默认测试堆（512MB）会 OOM，而 OOM 报错看起来像"解析器坏了"。
            // 普通单测用不满，设大无副作用。
            it.maxHeapSize = "2g"
            // 预赛数据集路径：从 Gradle 进程的 -D 透传给测试 JVM。
            // 不设就为空字符串 → IndexAbBenchTest 自动 skip（常规单测不受影响）。
            it.systemProperty("r56.benchKml", System.getProperty("r56.benchKml").orEmpty())
            it.systemProperty("r56.benchOut", System.getProperty("r56.benchOut").orEmpty())
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.extensions)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)
    // v0.2.1：SHP 直读 SAF 目录树拷贝通道（DocumentFile 枚举兄弟文件）
    implementation(libs.androidx.documentfile)

    implementation(libs.osmdroid.android)
    implementation(libs.coil.compose)

    // SHP 直读投影转换（CGCS2000/Beijing54/Xian80 高斯克吕格 → EPSG:4326）。
    // 纯 Java 开源库（国土云同款引擎官方版，调研 docs/v11_vector_load_research.md §3.2）。
    // LocationTech 版：groupId 与 Java 包名均为 org.locationtech.proj4j
    implementation("org.locationtech.proj4j:proj4j:1.3.0")

    // 几何算法（point-in-polygon 等）：图斑点选命中判定走 JTS，不手写射线法。
    // 与 proj4j 同属 LocationTech，纯 Java 无 Android 依赖，JVM 单测可直跑。
    // ⛔ 版本锁 1.19.0（见 gradle/libs.versions.toml）：1.20.0 的 relateng 模块在
    // Android ART 上 dex2oatd 硬失败（jts#1192）。升级前必须单独做真机冒烟。
    implementation(libs.locationtech.jts)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.play.services.location)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // 纯 JVM 单测：domain 层（WatermarkLineBuilder / 序列化）不碰 Android 类型，
    // 可以直接在 JVM 上跑，不需要 Robolectric 或模拟器。
    testImplementation(libs.junit)
    // KmlParser 用 org.xmlpull 的工厂取解析器；Android 运行时由系统提供实现，
    // 纯 JVM 下必须自带一个（kxml2），否则 newInstance() NPE、KML 解析无法单测。
    testImplementation(libs.kxml2)
}
