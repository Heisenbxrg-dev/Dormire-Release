// Dormire for Windows (and Linux): a Compose Desktop window on the same engine as the phone app
// (:api, :api-spotify), with the Web Player driven in a Chrome over the DevTools protocol (:host-cdp).
// Not part of the default build: add -Pdesktop (see run-desktop.bat).
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":api"))
    implementation(project(":api-spotify"))
    implementation(project(":host-cdp"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.swing)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
}

compose.desktop {
    application {
        mainClass = "app.dormire.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Dormire"
            packageVersion = "1.0.0"
            windows {
                menuGroup = "Dormire"
                shortcut = true
                dirChooser = true
            }
        }
    }
}
