import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
    alias(libs.plugins.play.publisher)
    alias(libs.plugins.kover)
    alias(libs.plugins.baselineprofile)
}

// Release signing is optional at configuration time: keystore.properties is
// gitignored (see keystore.properties.example) and only written by the
// release workflow from GitHub secrets.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties =
    Properties().apply {
        if (keystorePropertiesFile.exists()) {
            keystorePropertiesFile.inputStream().use { load(it) }
        }
    }

fun requiredSigningProperty(key: String): String =
    keystoreProperties.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: throw GradleException(
            "keystore.properties exists but has no value for '$key'. " +
                "See keystore.properties.example for the required fields.",
        )

android {
    // Lists the app's languages for the system's per-app language picker (Android 13+),
    // generated from the values-* folders; the default language is in res/resources.properties.
    androidResources {
        generateLocaleConfig = true
    }

    namespace = "com.zeitlerit.ncassistant"
    // Compose 1.13 (BOM 2026.11.01) requires compiling against API 37.1
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.zeitlerit.ncassistant"
        minSdk = 26
        targetSdk = 36
        // SemVer. versionCode = MAJOR * 10000 + MINOR * 100 + PATCH.
        // Keep both as literals: F-Droid's update checker reads them from here.
        // Use ./scripts/bump-version.sh to change them.
        versionCode = 300
        versionName = "0.3.0"

        testInstrumentationRunner = "com.zeitlerit.ncassistant.HiltTestRunner"
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = file(requiredSigningProperty("storeFile"))
                storePassword = requiredSigningProperty("storePassword")
                keyAlias = requiredSigningProperty("keyAlias")
                keyPassword = requiredSigningProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Required by com.github.nextcloud:Android-SingleSignOn
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // F-Droid: don't embed the Google-signed dependency metadata blob.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric (Compose UI tests on the JVM) needs merged resources.
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Live tests against a real Nextcloud (see LiveServerTest) only run when configured.
            it.environment("NC_TEST_URL", System.getenv("NC_TEST_URL") ?: "")
            it.environment("NC_TEST_USER", System.getenv("NC_TEST_USER") ?: "")
            it.environment("NC_TEST_PASSWORD", System.getenv("NC_TEST_PASSWORD") ?: "")
            it.maxHeapSize = "1g"
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

androidComponents {
    onVariants { variant ->
        // The build types the baseline profile plugin derives from release get a way for
        // the generator to sign in, which release itself never has.
        if (variant.buildType in listOf("nonMinifiedRelease", "benchmarkRelease")) {
            variant.sources.manifests.addStaticManifestFile("src/benchmark/AndroidManifest.xml")
            variant.sources.kotlin?.addStaticSourceDirectory("src/benchmark/java")
        }
        // app-release.apk -> NC-Assistant-<version>-release.apk, so a GitHub Release
        // attachment is identifiable on its own.
        variant.outputs.forEach { output ->
            if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                output.outputFileName.set("NC-Assistant-${android.defaultConfig.versionName}-${variant.buildType}.apk")
            }
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
}

// Coverage of the JVM tests: ./gradlew koverHtmlReportDebug (app/build/reports/kover).
kover {
    currentProject {
        instrumentation {
            // Only the app itself: instrumenting Android and Compose too makes the
            // Robolectric tests so slow that they run into idle timeouts.
            includedClasses.add("com.zeitlerit.ncassistant.*")
        }
    }
    reports {
        filters {
            excludes {
                // Generated code (Hilt/Dagger, Compose, serialization, BuildConfig) says nothing about our tests.
                classes(
                    "*.BuildConfig",
                    "*ComposableSingletons*",
                    "*_*Factory*",
                    "*_HiltModules*",
                    "*_MembersInjector",
                    "*_GeneratedInjector",
                    "*Hilt_*",
                    "*\$\$serializer",
                    "dagger.hilt.*",
                    "hilt_aggregated_deps.*",
                )
            }
        }
    }
}

// The generated profile is committed, so that normal builds (and F-Droid's
// reproducible ones) only package it and never need a device.
baselineProfile {
    saveInSrc = true
    automaticGenerationDuringBuild = false
}

// Play publishing is opt-in: play-service-account.json is gitignored and only
// written by release.yml's publish-play-store job.
val playServiceAccountFile = rootProject.file("play-service-account.json")
if (playServiceAccountFile.exists()) {
    play {
        serviceAccountCredentials.set(playServiceAccountFile)
        track.set("internal")
        defaultToAppBundles.set(true)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.glance.appwidget)
    // Only for LegacyCredentialReader (credentials stored by versions up to 0.2.0).
    implementation(libs.tink.android)
    implementation(libs.nextcloud.sso)
    // Installs the baseline profile for installs that don't come from Google Play.
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    // Hilt's own kotlin-metadata-jvm can lag behind the Kotlin version and then
    // rejects newer class metadata; keep it in step with the compiler.
    ksp(libs.kotlin.metadata.jvm)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.retrofit.core)
    implementation(libs.retrofit.kotlinx.serialization.converter)
    implementation(libs.okhttp.core)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.glance.appwidget.testing)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.security.crypto)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.hilt.android.testing)
    androidTestImplementation(libs.androidx.security.crypto)
    kspAndroidTest(libs.hilt.android.compiler)
    kspAndroidTest(libs.kotlin.metadata.jvm)
}
