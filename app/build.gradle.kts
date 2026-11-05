import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

/** Ключи подписи хранятся текстом (base64): в репозитории нет бинарных файлов. */
fun decodeKeystore(base64: String, name: String): File {
    val file = layout.buildDirectory.file("signing/$name").get().asFile
    file.parentFile.mkdirs()
    file.writeBytes(Base64.getMimeDecoder().decode(base64.trim()))
    return file
}

/** Шрифт Martian Mono лежит в `src/main/fonts` как base64 и раскодируется в ресурсы `font/` при сборке. */
abstract class DecodeFonts : DefaultTask() {
    @get:InputDirectory
    abstract val source: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun decode() {
        val out = outputDir.get().asFile.resolve("font")
        out.deleteRecursively()
        out.mkdirs()
        source.get().asFile.listFiles { f -> f.name.endsWith(".ttf.b64") }.orEmpty().forEach { f ->
            out.resolve(f.name.removeSuffix(".b64")).writeBytes(Base64.getMimeDecoder().decode(f.readText().trim()))
        }
    }
}

/** Значение из `-Pимя=…`, `gradle.properties` или переменной окружения; кавычки экранируются для BuildConfig. */
fun buildSetting(property: String, env: String, default: String = ""): String =
    (providers.gradleProperty(property).orNull ?: System.getenv(env))?.takeIf { it.isNotBlank() } ?: default

fun quoted(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

/**
 * RuStore Push для телефонов без сервисов Google: SDK подключается флагом `-Pnasmenu.rustorePush=true`
 * (`NASMENU_RUSTORE_PUSH=true`) с ID проекта из консоли RuStore. Без флага — заглушка, пуши только через FCM.
 */
val rustorePush = buildSetting("nasmenu.rustorePush", "NASMENU_RUSTORE_PUSH", "false") == "true"
val rustoreProjectId = buildSetting("nasmenu.rustoreProjectId", "NASMENU_RUSTORE_PROJECT_ID")
if (rustorePush && rustoreProjectId.isBlank()) {
    throw GradleException("RuStore Push: укажите ID проекта -Pnasmenu.rustoreProjectId=… или NASMENU_RUSTORE_PROJECT_ID (docs/PUSH.md).")
}

val decodeFonts = tasks.register<DecodeFonts>("decodeFonts") {
    source.set(layout.projectDirectory.dir("src/main/fonts"))
    outputDir.set(layout.buildDirectory.dir("generated/fonts/res"))
}

android {
    namespace = "ru.nasmenu.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.nasmenu.app"
        minSdk = 26
        targetSdk = 35
        // В CI номер сборки задаёт релизный workflow (NASMENU_VERSION_CODE), он растёт с каждой выкладкой.
        versionCode = buildSetting("nasmenu.versionCode", "NASMENU_VERSION_CODE", "2").toInt()
        versionName = buildSetting("nasmenu.versionName", "NASMENU_VERSION_NAME", "1.0.0")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Плитки карты: MapTiler Streets, шаблон URL с {z}/{x}/{y}. Ключ публичный (он всё равно виден в APK),
        // в консоли MapTiler ограничен User-Agent «ru.nasmenu.app» — его osmdroid берёт из имени пакета.
        buildConfigField(
            "String", "MAP_TILE_URL",
            quoted(buildSetting("nasmenu.mapTileUrl", "NASMENU_MAP_TILE_URL",
                "https://api.maptiler.com/maps/streets-v2/256/{z}/{x}/{y}.png?key=ETvoVmpXCWQbwFtXQ5zu")),
        )
        buildConfigField(
            "String", "MAP_ATTRIBUTION",
            quoted(buildSetting("nasmenu.mapAttribution", "NASMENU_MAP_ATTRIBUTION", "© MapTiler © OpenStreetMap contributors")),
        )
        // Пуши (FCM): проект Firebase «NaSmenu», приложение ru.nasmenu.app (docs/PUSH.md).
        // Это публичные параметры клиента из google-services.json, не секреты; переопределяются -P или переменными.
        buildConfigField("String", "FIREBASE_APP_ID",
            quoted(buildSetting("nasmenu.firebaseAppId", "NASMENU_FIREBASE_APP_ID", "1:906260650027:android:527bd9008028888c25f26e")))
        buildConfigField("String", "FIREBASE_API_KEY",
            quoted(buildSetting("nasmenu.firebaseApiKey", "NASMENU_FIREBASE_API_KEY", "AIzaSyA-ffaslHmhc1KkInEFtxaQc3hjIcA5cwg")))
        buildConfigField("String", "FIREBASE_PROJECT_ID",
            quoted(buildSetting("nasmenu.firebaseProjectId", "NASMENU_FIREBASE_PROJECT_ID", "nasmenu-bf8e6")))
        buildConfigField("String", "FIREBASE_SENDER_ID",
            quoted(buildSetting("nasmenu.firebaseSenderId", "NASMENU_FIREBASE_SENDER_ID", "906260650027")))
        // Сервис RuStore Push в манифесте включён только в сборке с SDK.
        manifestPlaceholders["rustorePush"] = rustorePush.toString()
        manifestPlaceholders["rustoreProjectId"] = rustoreProjectId
    }

    sourceSets {
        getByName("main") {
            java.srcDir(if (rustorePush) "src/rustore/kotlin" else "src/rustoreStub/kotlin")
        }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = decodeKeystore(file("signing/debug.keystore.b64").readText(), "debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            // Ключ: файлом (scripts/release.sh, NASMENU_KEYSTORE_FILE) или base64 (секрет GitHub Actions).
            val keystoreFile = System.getenv("NASMENU_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let { file(it) }
            val keystore = System.getenv("NASMENU_KEYSTORE_B64")
            if (keystoreFile != null || !keystore.isNullOrBlank()) {
                storeFile = keystoreFile ?: decodeKeystore(keystore!!, "release.keystore")
                storePassword = System.getenv("NASMENU_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("NASMENU_KEY_ALIAS")
                keyPassword = System.getenv("NASMENU_KEY_PASSWORD")
            } else {
                // Без секретов CI релизная сборка подписывается отладочным ключом — только для проверки.
                val debug = getByName("debug")
                storeFile = debug.storeFile
                storePassword = debug.storePassword
                keyAlias = debug.keyAlias
                keyPassword = debug.keyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // Эмулятор Android видит компьютер разработчика по адресу 10.0.2.2.
            buildConfigField("String", "API_BASE_URL", "\"http://10.0.2.2:8080\"")
            // У отладочной сборки свой пакет ru.nasmenu.app.debug — и своё приложение в Firebase.
            // Пока его ID не задан, отладочная сборка работает без пушей.
            buildConfigField("String", "FIREBASE_APP_ID",
                quoted(buildSetting("nasmenu.firebaseDebugAppId", "NASMENU_FIREBASE_DEBUG_APP_ID")))
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
            buildConfigField("String", "API_BASE_URL", "\"https://api.nasmenu.ru\"")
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
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/previous-compilation-data.bin")
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.maxHeapSize = "1536m"
                test.systemProperty("robolectric.logging", "stderr")
                test.systemProperty("robolectric.logging.enabled", "false")
                test.systemProperty("roborazzi.test.record", "true")
                test.systemProperty("roborazzi.record.filePathStrategy", "relativePathFromRoborazziContextOutputDirectory")
            }
        }
    }

    lint {
        abortOnError = true
        checkDependencies = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(decodeFonts, DecodeFonts::outputDir)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.security.crypto)
    implementation(libs.osmdroid)
    implementation(libs.firebase.messaging)
    if (rustorePush) implementation(libs.rustore.pushclient)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
}
