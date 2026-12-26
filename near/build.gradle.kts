// SPDX-License-Identifier: GPL-3.0-or-later
plugins { alias(libs.plugins.android.library) }

android {
    namespace = "io.github.abdelrahmanmahmoud237.nourman.near"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { warningsAsErrors = false; abortOnError = true }
}

dependencies {
    api(project(":player"))
    implementation(libs.androidx.core)
    testImplementation(libs.junit4)
}
