import com.android.build.api.instrumentation.*
import org.objectweb.asm.*
import com.android.build.api.artifact.SingleArtifact

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseAssistant = providers.provider { true }
val debugAssistant = releaseAssistant
val releaseIncludesSystemUi = true
val scopeTemplate = layout.projectDirectory.file("xposed-scope.list")
val scopeTasks = listOf("debug", "release").map { variant ->
    val output = layout.buildDirectory.dir("generated/liquidtabScope/$variant")
    android.sourceSets.getByName(variant).apply {
        resources.srcDir(output.get().dir("resources").asFile)
        assets.srcDir(output.get().dir("assets").asFile)
    }
    tasks.register("generate${variant.replaceFirstChar(Char::uppercaseChar)}LiquidTabScope") {
        inputs.file(scopeTemplate)
        outputs.dir(output)
        doLast {
            val entries = scopeTemplate.asFile.readLines()
            check(entries.distinct().size == entries.size && entries.all { it.isNotBlank() })
            val text = entries.joinToString(separator = "\n", postfix = "\n")
            for (file in listOf("resources/META-INF/xposed/scope.list", "assets/xposed_scope")) {
                output.get().file(file).asFile.apply { parentFile.mkdirs(); writeText(text) }
            }
        }
    }
}

android {
    namespace = "io.github.offlineglass"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "io.github.offlineglass"
        minSdk = 35
        targetSdk = 37
        versionCode = 229
        versionName = "3.0.1"
        buildConfigField("Boolean", "BETA_BUILD", "false")
        buildConfigField("boolean", "INCLUDE_SYSTEM_UI", "true")
        buildConfigField("boolean", "DEBUG_FUSION_TWO_ROWS", "false")
        buildConfigField("boolean", "INCLUDE_ASSISTANT", releaseAssistant.get().toString())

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
            buildConfigField("boolean", "DEBUG_FUSION_TWO_ROWS",
                (providers.gradleProperty("liquidtabDebugFusionTwoRows").orNull?.toBooleanStrict() ?: true).toString())
            buildConfigField("boolean", "INCLUDE_ASSISTANT", debugAssistant.get().toString())
            applicationIdSuffix = ""
            isMinifyEnabled = false
        }
        release {
            buildConfigField("boolean", "INCLUDE_SYSTEM_UI", releaseIncludesSystemUi.toString())
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
                "proguard-systemui.pro",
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
tasks.named("preBuild").configure { dependsOn(buildHomeLspNative, scopeTasks) }

// Glasmio 0.1.6 has no public face-fill override for Navigation buttons.
// Adapt the regular face color and dark backing before the renderer caches its recipe.
abstract class GlasmioFaceFactory : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData) =
        classData.className == "io.github.neoruaa.glasmio.glass.GlassDiffusionKt" ||
            classData.className == "io.github.neoruaa.glasmio.glass.NavigationMaterialRecipe\$Companion"

    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor =
        object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            private val target = "io/github/offlineglass/hook/adapters/xhs/XhsGlassFace"
            private val recipe = "Lio/github/neoruaa/glasmio/glass/NavigationMaterialRecipe;"
            private val material = "Lio/github/neoruaa/glasmio/glass/NavigationGlassMaterial;"
            private val color = "Landroidx/compose/ui/graphics/Color;"
            private var count = 0
            override fun visitMethod(access: Int, name: String, descriptor: String, signature: String?,
                                     exceptions: Array<out String>?): MethodVisitor {
                val next = super.visitMethod(access, name, descriptor, signature, exceptions)
                // Change the two endpoints before the library interpolates light/dark.
                val endpoint = name.substringBefore('-') == "resolve" &&
                    descriptor == "(Z$material$color${color}FF)$recipe"
                val backing = name == "regularGlassDiffusionRollOff" && descriptor == "(FFF)F"
                val weights = name == "regularGlassDiffusionFillWeights" &&
                    descriptor == "(FFF)Lio/github/neoruaa/glasmio/glass/GlassDiffusionFillWeights;"
                if (!endpoint && !backing && !weights) return next
                count++
                return object : MethodVisitor(Opcodes.ASM9, next) {
                    override fun visitCode() {
                        super.visitCode()
                        if (weights) {
                            super.visitVarInsn(Opcodes.FLOAD, 1)
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, target, "backing", "(F)F", false)
                            super.visitVarInsn(Opcodes.FSTORE, 1)
                        }
                    }
                    override fun visitInsn(opcode: Int) {
                        if (endpoint && opcode == Opcodes.ARETURN) {
                            super.visitVarInsn(Opcodes.ALOAD, 2)
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, target, "adjust", "($recipe$material)$recipe", false)
                        }
                        if (backing && opcode == Opcodes.FRETURN)
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, target, "backing", "(F)F", false)
                        super.visitInsn(opcode)
                    }
                    override fun visitMaxs(stack: Int, locals: Int) = super.visitMaxs(stack + 1, locals)
                }
            }
            override fun visitEnd() {
                val expected = if (classContext.currentClassData.className.endsWith("GlassDiffusionKt")) 2 else 1
                check(count == expected) { "Review Glasmio navigation material contract" }
                super.visitEnd()
            }
        }
}

// Glasmio 0.1.6 builds all navigation surface programs from one AGSL prefix.
// Keep its output gutter, shape field, tint, highlight and shadow. Replace only
// the angular exterior key/fill with the visible half of the legacy .60dp line.
abstract class GlasmioHairlineFactory : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData) =
        classData.className == "io.github.neoruaa.glasmio.glass.NativeGlassCompletionKt"

    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor =
        object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            private var prefixes = 0

            override fun visitMethod(access: Int, name: String, descriptor: String, signature: String?,
                                     exceptions: Array<out String>?): MethodVisitor {
                val next = super.visitMethod(access, name, descriptor, signature, exceptions)
                if (name != "<clinit>") return next
                return object : MethodVisitor(Opcodes.ASM9, next) {
                    override fun visitLdcInsn(value: Any) {
                        if (value !is String || "float nativeGlassStrokeKeyFill(" !in value) {
                            super.visitLdcInsn(value)
                            return
                        }
                        prefixes++
                        // Difference of two AA coverages, both measured from the lens SDF.
                        // Normalize by the uncovered fraction: compositing behind the face
                        // multiplies by it once, including at subpixel and diagonal edges.
                        val band = """
    float aa = max(abs(field.y) + abs(field.z), .0001);
    float coverage = nativeGlassShapeCoverage(field, shapeAlpha);
    float outer = clamp(.5 + (.30 * density - field.x) / aa, 0.0, 1.0) * shapeAlpha;
    float opacity = (threshold > 0.0 ? 78.0 : 70.0) / 255.0;
    return opacity * clamp((outer - coverage) / max(1.0 - coverage, .000001), 0.0, 1.0);
"""
                        // Premultiplied black behind the existing material contributes
                        // alpha only. Never reconstruct RGB from outside the captured view.
                        val compose = """
    return float4(coveredFace.rgb, coveredFace.a + (1.0 - coveredFace.a) * keyFill);
"""
                        fun replaceBody(src: String, function: String, anchor: String, body: String): String {
                            val start = src.indexOf(function)
                            val open = src.indexOf('{', start)
                            val close = src.indexOf("\n}", open)
                            check(start >= 0 && open > start && close > open && anchor in src.substring(open, close)) {
                                "Review Glasmio hairline contract for $function"
                            }
                            return src.replaceRange(open + 1, close + 1, body)
                        }
                        val shader = replaceBody(value, "float nativeGlassStrokeKeyFill(",
                            "nativeHighlightAngular(field.y, threshold)", band)
                        super.visitLdcInsn(replaceBody(shader, "float4 nativeGlassBackgroundCompletion(",
                            "float extendedAlpha", compose))
                    }
                }
            }
            override fun visitEnd() {
                check(prefixes == 1) { "Review Glasmio completion shader prefix" }
                super.visitEnd()
            }
        }
}

androidComponents.onVariants { variant ->
    variant.instrumentation.transformClassesWith(GlasmioHairlineFactory::class.java, InstrumentationScope.ALL) {}
    variant.instrumentation.transformClassesWith(GlasmioFaceFactory::class.java, InstrumentationScope.ALL) {}
    val enabled = if (variant.buildType == "debug") debugAssistant else releaseAssistant
    if (enabled.get()) {
        val suffix = variant.name.replaceFirstChar(Char::uppercaseChar)
        val apk = variant.artifacts.get(SingleArtifact.APK)
        val verifier = rootProject.file("tools/tests/assistant_widget_apk.py")
        val verify = tasks.register<Exec>("verify${suffix}AssistantWidgetApk") {
            inputs.dir(apk)
            inputs.file(verifier)
            commandLine("py", "-3", verifier.absolutePath, apk.get().asFile.absolutePath)
        }
        tasks.matching { it.name == "assemble$suffix" }.configureEach { dependsOn(verify) }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("io.github.neoruaa.glasmio:glasmio-scaffold:0.1.6") {
        exclude(group = "androidx.navigation3")
    }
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
