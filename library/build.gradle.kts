// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
}

android {
    namespace = "io.github.abdelrahmanmahmoud237.nourman.library"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = "30.0.16248370"
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += providers.gradleProperty("nourman.abis").get().split(',') }
        // Only JNI crosses this library's boundary, so it can carry its own C++ runtime.
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static"; targets += "nourman_tags" } }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["androidTest"].assets.srcDirs("../testdata/generated", "schemas")
}

room3 { schemaDirectory("$projectDir/schemas") }

dependencies {
    api(project(":lyrics"))
    implementation(project(":player"))
    implementation(libs.androidx.core)
    implementation(libs.coroutines.android)
    implementation(libs.datastore.preferences)
    implementation(libs.room3.paging)
    api(libs.room3.runtime)
    implementation(libs.sqlite.bundled)
    implementation(libs.work.runtime)
    ksp(libs.room3.compiler)
    testImplementation(libs.junit4)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.coroutines.test)
}
