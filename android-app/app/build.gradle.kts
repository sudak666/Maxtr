import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

// Release signing reads from a local, gitignored keystore.properties (see
// .gitignore) so the real keystore path/passwords never touch source
// control or an agent's own context — copy keystore.properties.example to
// keystore.properties and fill in the real values yourself. This is the
// SAME upload key the old TWA build (published to Play's Closed testing
// track, package ua.rytm.app, 2026-07-29) was already signed with — Play
// requires every new upload for an existing package to share that same
// upload-key lineage, so the native app can only replace it, not use a
// fresh key.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) keystorePropertiesFile.inputStream().use { load(it) }
}

// Room schema JSON is exported and committed so every future version bump
// can be diffed and covered by a real Migration instead of the destructive fallback.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "ua.rytm.app"
    // Compose 1.13 (BOM 2026.11.01) requires API 37.1 to compile against.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "ua.rytm.app"
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Bumped past the TWA build's own versionCode 1 (2026-07-29 Closed
        // testing release) — Play rejects an upload whose versionCode
        // doesn't strictly increase over the package's last one, TWA or not.
        // versionCode 2 was itself already uploaded to Play Console's
        // Closed testing track (ANDROID_MIGRATION.md step 54); 3 (PR #489)
        // and 4 (bottom-nav perf fix) were uploaded too. Bumped to 5 for the
        // Shopping-removal batch, same strict-increase requirement.
        versionCode = 101
        versionName = "2.34.0"
        // Dev/test-only escape hatch to point Firebase Auth/Firestore at the local
        // emulator suite instead of production maxtr-c238f — off by default, opt in
        // with `./gradlew assembleDebug -PuseFirebaseEmulator=true`. See
        // ANDROID_MIGRATION.md's step-14/15 sections for why this exists: verifying
        // Firestore sync code needs a signed-in user, and this repo can't complete a
        // real Google sign-in (no live account) or type real credentials into
        // anything — anonymous auth against a local emulator is the honest way to
        // actually exercise this code path instead of leaving it merely compiled.
        buildConfigField("boolean", "USE_FIREBASE_EMULATOR", (project.findProperty("useFirebaseEmulator") == "true").toString())
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8 on: material-icons-extended alone ships ~2000 vectors of
            // which the app uses ~10%, and nothing was being stripped.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Only wired up once keystore.properties exists locally (see its
            // own doc comment above) — an unsigned/local-only release build
            // still works for `bundleRelease` without it, it just won't
            // produce something Play will accept as an update to the
            // existing package.
            if (keystorePropertiesFile.exists()) signingConfig = signingConfigs.getByName("release")
            // Makes `bundleRelease` also emit native-debug-symbols.zip
            // (alongside app-release.aab) so Play Console's "upload debug
            // symbols" warning has something to attach — lets Play Console
            // symbolicate native (SQLCipher etc.) crash/ANR stack traces
            // instead of showing raw addresses.
            ndk {
                debugSymbolLevel = "FULL"
            }
        }
        // Side-by-side QA build: same R8/release code as Play, but its own
        // package (ua.rytm.app.qa, registered as a separate Firebase Android
        // app with the upload key's SHA) so it installs next to the
        // Play-signed app, plus <profileable shell> (src/qa) for real
        // on-device gfxinfo/Perfetto measurements. Never uploaded to Play.
        create("qa") {
            initWith(getByName("release"))
            applicationIdSuffix = ".qa"
            versionNameSuffix = "-qa"
            matchingFallbacks += listOf("release")
            // -Prytm.qaNoMinify: a non-minified QA install for recording the
            // Baseline Profile (real class names; R8 maps them into release).
            if (project.hasProperty("rytm.qaNoMinify")) {
                isMinifyEnabled = false
                isShrinkResources = false
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Robolectric tests need merged resources (R.string lookups, Room in-memory).
    testOptions { unitTests.isIncludeAndroidResources = true }
    // Exported Room schemas as debug-only assets: RytmMigrationPathTest (Robolectric)
    // builds old DB versions from them. Never part of release/qa builds.
    sourceSets.getByName("debug").assets.srcDir("$projectDir/schemas")
    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    // In-app locale switching needs both bundled translations available offline.
    bundle.language.enableSplit = false
}

// Compose compiler stability/metrics reports — design-audit stage 4 flagged
// this as deferred because the repo had no Android CI job to run it in
// (see .github/workflows/smoke-test.yml's "android" job, added alongside
// this). Off by default (adds real time to every build) — pass
// -PcomposeCompilerReports=true to generate app/build/compose_compiler/
// *-composables.txt / *-classes.txt, which list every composable's
// skippability and every class's stability, the same report the design
// audit would have used to verify CategoryColor.kt's stage-4 recomposition
// fix instead of reasoning about it from the source alone.
if (project.hasProperty("composeCompilerReports")) {
    composeCompiler {
        reportsDestination = layout.buildDirectory.dir("compose_compiler")
        metricsDestination = layout.buildDirectory.dir("compose_compiler")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.functions)
    implementation(libs.firebase.crashlytics)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.profileinstaller)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // bcpkix only serves certificate-encrypted PDFs, which bank statements are not;
    // it also brought an empty trust-all TrustManager (lint TrustAllX509TrustManager).
    implementation("com.tom-roush:pdfbox-android:2.0.27.0") {
        exclude(group = "org.bouncycastle", module = "bcpkix-jdk15to18")
    }
    implementation("com.android.billingclient:billing-ktx:8.0.0")
    debugImplementation(libs.androidx.ui.tooling)
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("io.mockk:mockk:1.14.13")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation(libs.androidx.room.testing)
}
