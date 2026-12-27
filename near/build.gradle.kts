// SPDX-License-Identifier: GPL-3.0-or-later
plugins { alias(libs.plugins.android.library) }

android {
    namespace = "io.github.abdelrahmanmahmoud237.nourman.near"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The simulated phones are for the tests on a computer and for those on a device.
    sourceSets["test"].kotlin.directories += "src/shared/kotlin"
    sourceSets["androidTest"].kotlin.directories += "src/shared/kotlin"
    lint { warningsAsErrors = false; abortOnError = true }
    // They mostly wait for each other, so several classes can do that at the same time.
    testOptions { unitTests.all { it.maxParallelForks = 3 } }
}

dependencies {
    api(project(":player"))
    implementation(libs.androidx.core)
    testImplementation(libs.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
