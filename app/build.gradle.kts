// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.abdelrahmanmahmoud237.nourman"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = "30.0.16248370"
    defaultConfig {
        applicationId = "io.github.abdelrahmanmahmoud237.nourman"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        // Other libraries ship more ABIs than libmpv is built for.
        ndk { abiFilters += providers.gradleProperty("nourman.abis").get().split(',') }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Dependency metadata is an opaque signed blob that breaks F-Droid's reproducible build checks.
    dependenciesInfo { includeInApk = false; includeInBundle = false }
}

dependencies {
    implementation(project(":library"))
    implementation(project(":player"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.paging.compose)
    implementation(libs.work.runtime)
}

// Fails the build if any dependency brings a network permission back in.
androidComponents.onVariants { variant ->
    val check = tasks.register<CheckPermissions>("check${variant.name.replaceFirstChar(Char::uppercase)}Permissions") {
        manifest = variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST)
        marker = layout.buildDirectory.file("reports/permissions/${variant.name}.txt")
    }
    tasks.matching { it.name == "assemble${variant.name.replaceFirstChar(Char::uppercase)}" }
        .configureEach { dependsOn(check) }
}

abstract class CheckPermissions : DefaultTask() {
    @get:InputFile abstract val manifest: RegularFileProperty
    @get:OutputFile abstract val marker: RegularFileProperty

    @TaskAction fun check() {
        val used = Regex("uses-permission[^>]*android:name=\"([^\"]+)\"")
            .findAll(manifest.get().asFile.readText()).map { it.groupValues[1] }.toList()
        val banned = used.filter { "INTERNET" in it || "NETWORK" in it || "WIFI" in it }
        if (banned.isNotEmpty()) throw GradleException("Network permissions are not allowed: $banned")
        marker.get().asFile.writeText(used.joinToString("\n"))
    }
}
