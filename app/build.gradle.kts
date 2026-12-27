// SPDX-License-Identifier: GPL-3.0-or-later
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.baselineprofile)
}

// Only the person who makes releases has this file. Without it, release builds are unsigned. See docs/RELEASE.md.
val keystore = Properties().apply {
    providers.fileContents(rootProject.layout.projectDirectory.file("keystore.properties")).asText.orNull?.let { load(it.reader()) }
}

android {
    namespace = "io.github.abdelrahmanmahmoud237.nourman"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = "30.0.16248370"
    defaultConfig {
        applicationId = "io.github.abdelrahmanmahmoud237.nourman"
        minSdk = 26
        targetSdk = 37
        versionCode = 4
        versionName = "0.11.0"
        // Other libraries ship more ABIs than libmpv is built for.
        ndk { abiFilters += providers.gradleProperty("nourman.abis").get().split(',') }
    }
    if (!keystore.isEmpty) signingConfigs.create("release") {
        storeFile = rootProject.file(keystore.getProperty("storeFile"))
        storePassword = keystore.getProperty("storePassword")
        keyAlias = keystore.getProperty("keyAlias")
        keyPassword = keystore.getProperty("keyPassword")
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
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
    implementation(project(":near"))
    implementation(project(":player"))
    implementation(project(":ui"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.androidx.activity.compose)
    implementation(libs.work.runtime)
    baselineProfile(project(":benchmark"))
}

baselineProfile {
    // The profile is part of the source, so that every build, also at F-Droid, is the same without a phone.
    automaticGenerationDuringBuild = false
    saveInSrc = true
    mergeIntoMain = true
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

// Phones pass the app on to each other, so its licence has to travel with it.
androidComponents.onVariants { variant ->
    val licenses = tasks.register<CopyLicenses>("copy${variant.name.replaceFirstChar(Char::uppercase)}Licenses") {
        texts.from(rootProject.files("LICENSE", "THIRD_PARTY_NOTICES.md"))
    }
    variant.sources.assets?.addGeneratedSourceDirectory(licenses, CopyLicenses::assets)
}

abstract class CopyLicenses : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val texts: ConfigurableFileCollection
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction fun copy() = texts.forEach { it.copyTo(assets.get().file("licenses/${it.name}").asFile, overwrite = true) }
}

abstract class CheckPermissions : DefaultTask() {
    @get:InputFile abstract val manifest: RegularFileProperty
    @get:OutputFile abstract val marker: RegularFileProperty

    @TaskAction fun check() {
        val used = Regex("uses-permission[^>]*android:name=\"([^\"]+)\"")
            .findAll(manifest.get().asFile.readText()).map { it.groupValues[1] }.toList()
        val banned = used.filter { name -> listOf("INTERNET", "NETWORK", "WIFI", "LOCATION").any { it in name } }
        if (banned.isNotEmpty()) throw GradleException("The app promises to do without these permissions: $banned")
        marker.get().asFile.writeText(used.joinToString("\n"))
    }
}
