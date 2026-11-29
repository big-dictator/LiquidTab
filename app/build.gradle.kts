plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val scopeTemplate = layout.projectDirectory.file("xposed-scope.list")
val generatedScope = layout.buildDirectory.dir("generated/liquidtabScope")
val generatedLegacyScope = layout.buildDirectory.dir("generated/liquidtabLegacyScope")
val generateLiquidTabScope by tasks.registering {
    inputs.file(scopeTemplate)
    outputs.dirs(generatedScope, generatedLegacyScope)
    doLast {
        val entries = scopeTemplate.asFile.readLines()
        val output = generatedScope.get().file("META-INF/xposed/scope.list").asFile
        output.parentFile.mkdirs()
        val scopeText = entries.joinToString(separator = "\n", postfix = "\n")
        output.writeText(scopeText)
        val legacy = generatedLegacyScope.get().file("xposed_scope").asFile
        legacy.parentFile.mkdirs()
        legacy.writeText(scopeText)
    }
}

android {
    sourceSets.getByName("main").resources.srcDir(generatedScope.get().asFile)
    sourceSets.getByName("main").assets.srcDir(generatedLegacyScope.get().asFile)
    namespace = "io.github.offlineglass"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.offlineglass"
        minSdk = 35
        targetSdk = 37
        versionCode = 226
        versionName = "2.2.0"
        buildConfigField("Boolean", "BETA_BUILD", "false")

        vectorDrawables.useSupportLibrary = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        jvmToolchain(21)
    }

    packaging {
        jniLibs.useLegacyPackaging = false
        jniLibs.keepDebugSymbols += "**/libliquidtab_home_*.so"
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "META-INF/versions/**"
        )
    }

    buildTypes {
        debug {
            applicationIdSuffix = ""
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

val homeNativeSource = file("src/main/java/io/github/offlineglass/hook/adapters/mi_home/native")
val buildHomeLspNative by tasks.registering(Exec::class) {
    workingDir(rootProject.projectDir)
    commandLine("py", File(homeNativeSource, "inprocess/build.py").absolutePath)
    inputs.dir(homeNativeSource)
    outputs.dir(file("src/main/assets/mi_home_inprocess"))
    outputs.dir(file("src/main/jniLibs/arm64-v8a"))
}
tasks.named("preBuild").configure { dependsOn(buildHomeLspNative, generateLiquidTabScope) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3:material3:1.5.0-alpha24")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    // Canonical smoothed-corner geometry shared by View/Canvas and Compose.
    implementation("androidx.graphics:graphics-shapes:1.1.0")

    // Navigation 3 owns the secondary-page back stack and predictive-back transition.
    implementation("androidx.navigation3:navigation3-runtime:1.1.4")
    implementation("androidx.navigationevent:navigationevent-compose:1.1.2")

    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-icons-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-squircle-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-navigation3-ui-android:0.9.3")

    compileOnly("io.github.libxposed:api:101.0.1")
    implementation("io.github.libxposed:service:101.0.0")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
}
