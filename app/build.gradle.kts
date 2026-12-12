import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val keystorePropsFile = listOf(
    file("keystore.properties"),
    rootProject.file("keystore.properties")
).firstOrNull { it.exists() }

val keystoreProps = Properties().apply {
    if (keystorePropsFile != null) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.jarvis.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jarvis.assistant"
        minSdk = 31
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        create("release") {
            if (keystorePropsFile != null) {
                val storePath = keystoreProps.getProperty("storeFile", "")
                if (storePath.isNotEmpty()) {
                    storeFile = file(storePath)
                }
                storePassword = keystoreProps.getProperty("storePassword", "")
                keyAlias = keystoreProps.getProperty("keyAlias", "")
                keyPassword = keystoreProps.getProperty("keyPassword", "")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            testProguardFiles("proguard-rules.pro")
        }
    }

    androidResources {
        noCompress += listOf("gguf", "bin", "onnx", "txt")
    }

    sourceSets {
        getByName("main") {
            assets.srcDirs("src/main/assets", "src/main/assets/wakewords")
        }
        getByName("test") {
            java.srcDir("src/sharedTest/java")
        }
        getByName("androidTest") {
            java.srcDir("src/sharedTest/java")
        }
    }

    packaging {
        jniLibs {
            pickFirsts += "lib/arm64-v8a/libonnxruntime.so"
            useLegacyPackaging = false
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = false
    }

    testBuildType = "release"

    buildFeatures {
        compose = true
        buildConfig = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

gradle.taskGraph.whenReady {
    val needsRelease = allTasks.any {
        it.project == project && (
            it.name == "assembleRelease" ||
                it.name == "bundleRelease" ||
                it.name == "packageRelease"
            )
    }
    if (needsRelease && keystorePropsFile == null) {
        throw GradleException(
            "Missing keystore.properties for release build. Copy app/keystore.properties.example " +
                "to app/keystore.properties and generate a keystore with keytool."
        )
    }
}

abstract class VerifyNoForbiddenApisTask : DefaultTask() {
    @TaskAction
    fun verify() {
        val appDir = project.projectDir
        val rootDir = project.rootDir

        val scanRoots = listOf(
            File(appDir, "src/main/java"),
            File(appDir, "src/main/res"),
            File(appDir, "src/main/AndroidManifest.xml"),
            File(rootDir, "whisper-native/src/main/java"),
            File(rootDir, "llama-native/src/main/java")
        )

        val globalRules = listOf(
            Regex("""TODO|FIXME|NotImplementedError|XXX"""),
            Regex("""NotificationListenerService|BIND_NOTIFICATION_LISTENER_SERVICE"""),
            Regex("""TYPE_APPLICATION_OVERLAY"""),
            Regex("""androidx\.room|SQLiteOpenHelper|android\.database\.sqlite|androidx\.datastore"""),
            Regex("""okhttp|retrofit|firebase|com\.google\.android\.gms""", RegexOption.IGNORE_CASE),
            Regex("""WorkManager|AlarmManager|JobScheduler|PeriodicWorkRequest|SCHEDULE_EXACT_ALARM|USE_EXACT_ALARM"""),
            Regex("""MediaProjection|ClipboardManager"""),
            Regex("""QUERY_ALL_PACKAGES|READ_SMS|RECEIVE_SMS|READ_EXTERNAL_STORAGE|WRITE_EXTERNAL_STORAGE|ACCESS_FINE_LOCATION|ACCESS_COARSE_LOCATION|android\.permission\.CAMERA|WAKE_LOCK|USE_FULL_SCREEN_INTENT|android\.permission\.INTERNET"""),
            Regex("""porcupine|picovoice|\.ppn""", RegexOption.IGNORE_CASE),
            Regex("""delay\(16|delay\(1000 */ *60""")
        )

        val bootRule = Regex("""RECEIVE_BOOT_COMPLETED|BOOT_COMPLETED""")

        val netRule = Regex("""java\.net|HttpURLConnection|URLEncoder|OkHttpClient|java\.net\.Socket|android\.webkit\.WebView|openConnection\(""")
        val logRule = Regex("""Log\.(e|w)\(""")

        val violations = mutableListOf<String>()

        fun scanFile(file: File) {
            if (!file.exists() || !file.isFile) return
            val ext = file.extension.lowercase()
            if (ext !in setOf("kt", "java", "xml", "pro")) return
            val normPath = file.absolutePath.replace('\\', '/')

            file.readLines().forEachIndexed { idx, line ->
                val lineNo = idx + 1
                for (rule in globalRules) {
                    if (rule.containsMatchIn(line)) {
                        violations.add("${file.path}:$lineNo:${rule.pattern}")
                    }
                }
                if (bootRule.containsMatchIn(line) &&
                    !normPath.endsWith("/AndroidManifest.xml") &&
                    !normPath.endsWith("/wake/BootReceiver.kt")
                ) {
                    violations.add("${file.path}:$lineNo:${bootRule.pattern}")
                }
                if (netRule.containsMatchIn(line)) {
                    violations.add("${file.path}:$lineNo:${netRule.pattern}")
                }
                if (logRule.containsMatchIn(line) && !normPath.endsWith("/error/ErrorReporter.kt")) {
                    violations.add("${file.path}:$lineNo:${logRule.pattern}")
                }
            }
        }

        for (root in scanRoots) {
            if (!root.exists()) continue
            if (root.isFile) {
                scanFile(root)
            } else {
                root.walkTopDown().filter { it.isFile }.forEach { scanFile(it) }
            }
        }

        // Check wakewords directory for .ppn or forbidden names
        val wakeDir = File(appDir, "src/main/assets/wakewords")
        if (wakeDir.exists() && wakeDir.isDirectory) {
            val wakeFiles = wakeDir.listFiles()?.filter { it.isFile }?.map { it.name }?.sorted().orEmpty()
            for (name in wakeFiles) {
                if (name.endsWith(".ppn", ignoreCase = true) ||
                    name.contains("porcupine", ignoreCase = true) ||
                    name.contains("picovoice", ignoreCase = true)
                ) {
                    violations.add("${File(wakeDir, name).path}:1:forbidden_wake_asset")
                }
            }
            println("wake assets: ${wakeFiles.joinToString(", ")}")
        } else {
            println("no wake assets present")
        }

        // Check manifest <uses-permission> exact set
        val manifestFile = File(appDir, "src/main/AndroidManifest.xml")
        val manifestText = manifestFile.readText()
        val permRegex = Regex("""<uses-permission\s+android:name="([^"]+)"""")
        val foundPerms = permRegex.findAll(manifestText).map { it.groupValues[1] }.toSet()
        val expectedPerms = setOf(
            "android.permission.RECORD_AUDIO",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_MICROPHONE",
            "android.permission.POST_NOTIFICATIONS",
            "com.android.alarm.permission.SET_ALARM",
            "android.permission.VIBRATE",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.CALL_PHONE",
            "android.permission.ANSWER_PHONE_CALLS",
            "android.permission.READ_CONTACTS",
            "android.permission.SEND_SMS",
            "android.permission.WRITE_SETTINGS",
            "android.permission.ACCESS_NOTIFICATION_POLICY",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
            "android.permission.RECEIVE_BOOT_COMPLETED"
        )
        if (foundPerms != expectedPerms) {
            violations.add("${manifestFile.path}:1:permissions_mismatch found=$foundPerms expected=$expectedPerms")
        } else {
            println("permissions verified (${foundPerms.size}): ${foundPerms.sorted().joinToString(", ")}")
        }

        // Check merged manifest if present for NotificationListenerService
        val mergedManifest = File(appDir, "build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml")
        if (mergedManifest.exists() && mergedManifest.readText().contains("NotificationListenerService")) {
            violations.add("${mergedManifest.path}:1:NotificationListenerService")
        }

        // Asset budget check
        val modelsDir = File(appDir, "src/main/assets/models")
        if (modelsDir.exists() && modelsDir.isDirectory) {
            val totalBytes = modelsDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val totalMb = totalBytes / (1024.0 * 1024.0)
            println("models total: ${String.format("%.2f", totalMb)} MB ($totalBytes bytes)")
            if (totalBytes > 800L * 1024L * 1024L) {
                violations.add("${modelsDir.path}:1:models_exceed_800MB ($totalBytes bytes)")
            }
        } else {
            println("no models present (0 MB)")
        }

        // Verify Dispatcher enforces ActionPolicy, SecurePolicy, and ScreenGuard
        val dispatcherFile = File(appDir, "src/main/java/com/jarvis/assistant/accessibility/Dispatcher.kt")
        if (!dispatcherFile.exists()) {
            violations.add("${dispatcherFile.path}:1:missing_dispatcher")
        } else {
            val dispText = dispatcherFile.readText()
            if (!dispText.contains("ActionPolicy.classify(") ||
                !dispText.contains("SecurePolicy.isBlocked(") ||
                !dispText.contains("inspectScreenGuard()")
            ) {
                violations.add("${dispatcherFile.path}:1:safety_policy_bypass_detected")
            }
        }

        if (violations.isNotEmpty()) {
            throw GradleException("Forbidden APIs/policy violations:\n" + violations.joinToString("\n"))
        }
    }
}

val verifyNoForbiddenApis = tasks.register<VerifyNoForbiddenApisTask>("verifyNoForbiddenApis") {
    group = "verification"
    description = "Verifies no forbidden APIs, permissions, or assets exist."
}

val verifyModelAssets = tasks.register("verifyModelAssets") {
    group = "verification"
    description = "Verifies all required model and wakeword assets exist and are non-empty."
    doLast {
        val assetsDir = file("src/main/assets")
        val requiredFiles = listOf(
            "models/piper/piper-voice.onnx",
            "models/piper/tokens.txt",
            "wakewords/hey_jarvis.onnx",
            "wakewords/melspectrogram.onnx",
            "wakewords/embedding_model.onnx"
        )
        for (relPath in requiredFiles) {
            val f = File(assetsDir, relPath)
            if (!f.exists() || !f.isFile || f.length() <= 0L) {
                throw GradleException("Missing or empty required model asset: ${f.path}")
            }
        }
        val espeakDir = File(assetsDir, "espeak-ng-data")
        val espeakFiles = espeakDir.walkTopDown().filter { it.isFile }.count()
        if (!espeakDir.exists() || !espeakDir.isDirectory || espeakFiles < 10) {
            throw GradleException("Missing or incomplete espeak-ng-data directory: ${espeakDir.path} (found $espeakFiles files)")
        }
        println("Verified ${requiredFiles.size} required model/wake assets and $espeakFiles espeak-ng-data files.")
    }
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
    dependsOn(verifyModelAssets)
}

tasks.named("preBuild") {
    dependsOn(verifyNoForbiddenApis)
}

tasks.named("check") {
    dependsOn(verifyNoForbiddenApis)
}

dependencies {
    implementation(project(":whisper-native"))
    implementation(project(":llama-native"))
    implementation(files("libs/sherpa-onnx-2.0.3.jar"))
    implementation("xyz.rementia:openwakeword:0.1.5")

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.compose.material:material-icons-core")

    implementation(libs.kotlinx.coroutines.android)

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("com.google.guava:listenablefuture:1.0")
}
