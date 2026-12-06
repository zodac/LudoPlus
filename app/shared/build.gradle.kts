// The game's platform-neutral code, as a Kotlin Multiplatform library (consumed by :app:android, which builds the APK).
// Android is its one target. Platform code lives in androidMain, behind the expect/actual and PlatformServices seams;
// CommonCodeIsPlatformNeutralTest keeps Android and JDK APIs out of commonMain, so another target can be added back.
// See .claude/MULTIPLATFORM.md.
plugins {
    // The Android target, SDK levels, Java version, and the strict compiler and lint rules: build-logic's
    // KotlinMultiplatformConventionPlugin. (AGP 9 won't combine Kotlin Multiplatform with com.android.application,
    // which is why the APK is built by the separate :app:android module.)
    id("ludo.kotlin.multiplatform")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
}

kotlin {
    android {
        namespace = "net.zodac.ludoplus.shared"
        // Compose Multiplatform resources (composeResources/) ship inside the AAR as Android assets.
        androidResources { enable = true }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.androidx.room.runtime)
            implementation(libs.androidx.datastore.preferences.core)
            // Gzip for the cloud save (online/CloudSaveCodec). Already in the APK as DataStore's file layer.
            implementation(libs.okio)
            implementation(libs.aboutlibraries.core)

            // The UI. `api`, not `implementation`, for the handful :app:android's own Compose code (MainActivity
            // and the Android licence view) builds on too.
            api(libs.jetbrains.compose.runtime)
            api(libs.jetbrains.compose.foundation)
            api(libs.jetbrains.compose.ui)
            api(libs.jetbrains.compose.material3)
            implementation(libs.jetbrains.compose.ui.tooling.preview)
            // api: the style catalogues and achievement banners put StringResources in their public types.
            api(libs.jetbrains.compose.components.resources)
            implementation(libs.jetbrains.lifecycle.viewmodel.compose)
            implementation(libs.jetbrains.lifecycle.runtime.compose)
            implementation(libs.jetbrains.navigation.compose)
            implementation(libs.jetbrains.navigationevent.compose)
        }
        androidMain.dependencies {
            // On Android, JetBrains' navigation-compose resolves to the androidx release it wraps; this
            // lifts it to androidx's newer one on the same line (the JetBrains API the shared code
            // compiles against is a subset of it).
            implementation(libs.androidx.navigation.compose)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            // The shared UI's tests: runComposeUiTest, the multiplatform test API.
            implementation(libs.jetbrains.compose.ui.test)
        }
        getByName("androidHostTest").dependencies {
            // Android's org.json is a stub on the JVM (every method throws), and AboutLibraries'
            // Android parser - behind parseLicenseReport - uses it.
            implementation(libs.org.json)
            // commonTest's UI tests run under Robolectric here (see PlatformUiTest.android.kt): a ComponentActivity to host
            // them, from the test manifest.
            implementation(libs.robolectric)
            implementation(libs.androidx.junit)
            implementation(project.dependencies.platform(libs.androidx.compose.bom))
            implementation(libs.androidx.ui.test.manifest)
        }
    }
}

// Compose's multiplatform test API (ComposeUiTest, runComposeUiTest) is all still marked experimental; every UI test
// uses it.
kotlin.sourceSets.matching { it.name.endsWith("Test") }.configureEach {
    languageSettings.optIn("androidx.compose.ui.test.ExperimentalTestApi")
}

compose.resources {
    packageOfResClass = "net.zodac.ludoplus.resources"
    publicResClass = false
}

room {
    // Every schema version is exported here and committed, so a future migration can be tested
    // against the real shape of the version it migrates from.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    // Room's compiler, generating the target's AppDatabaseConstructor.
    add("kspAndroid", libs.androidx.room.compiler)
}

// CI, the dependency-update script and day-to-day habit all run `./gradlew testDebugUnitTest` (the
// name :app:android's unit tests have). A KMP library's tests have other names, so this answers to
// that one too, rather than every one of those callers having to learn the new task names.
tasks.register("testDebugUnitTest") {
    group = "verification"
    description = "Runs the shared module's tests as Android runs them."
    dependsOn("testAndroidHostTest")
}

// The test classes run in up to four JVMs, one per two cores (two on CI's 4-core runners). Each builds its own
// Robolectric sandbox, which takes 5-7s, so more JVMs help less each time: on a 16-core machine 1, 2 and 4 took 89s,
// 72s and 63s.
//
// The benchmarks (net.zodac.ludoplus.benchmark, the benchmark skill) run only with -Pbenchmark, and then alone, in one JVM,
// every time: -Pbenchmark.only=<ids or names>, -Pbenchmark.runs=<n>, and -Pbenchmark.label=<name> (kept apart in the
// report's file name) pass through to them.
val benchmark = providers.gradleProperty("benchmark").isPresent
tasks.withType<Test>().configureEach {
    if (benchmark) {
        maxParallelForks = 1
        filter.includeTestsMatching("net.zodac.ludoplus.benchmark.*")
        outputs.upToDateWhen { false }
        systemProperty("ludoplus.benchmark.reports", layout.buildDirectory.dir("reports/benchmarks").get().asFile.absolutePath)
        for (option in listOf("only", "runs", "label")) {
            providers.gradleProperty("benchmark.$option").orNull?.let { systemProperty("ludoplus.benchmark.$option", it) }
        }
    } else {
        maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        filter.excludeTestsMatching("net.zodac.ludoplus.benchmark.*")
    }
}
