import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.sqldelight)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

sqldelight {
    databases {
        create("NaSmenuDb") {
            packageName.set("ru.nasmenu.core.db")
            // Диалект SQLite 3.18 = Android 8.0 (minSdk 26): запросы, которых нет на старых
            // устройствах, просто не скомпилируются.
            dialect(libs.sqldelight.dialect318)
        }
    }
}

dependencies {
    api(libs.sqldelight.runtime)
    api(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.sqldelight.jdbc.driver)
}

tasks.test {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
