plugins {
    `kotlin-dsl`
    // kotlin("jvm") version "2.1.0"
}

gradlePlugin {
    plugins {
        register("telegramBuildPlugin") {
            id = "org.rudy.chat.build-plugin"
            implementationClass = "org.rudy.chat.plugin.TelegramBuildPlugin"
        }
        register("telegramBuildAppPlugin") {
            id = "org.rudy.chat.build-app-plugin"
            implementationClass = "org.rudy.chat.plugin.TelegramBuildAppPlugin"
        }
        register("schemeTests") {
            id = "org.rudy.chat.scheme-tests"
            implementationClass = "org.rudy.chat.schemetests.SchemeTestsPlugin"
        }
    }
}

repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    incremental = false
}

dependencies {
    implementation(gradleApi())
    implementation("com.android.tools.build:gradle:9.5.2")

    implementation("com.squareup.moshi:moshi:1.15.0")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.0")
    implementation("com.github.javaparser:javaparser-core:3.25.4")
    implementation("com.squareup:kotlinpoet:1.15.0")
    implementation("com.google.code.gson:gson:2.11.0")
}