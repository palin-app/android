import org.gradle.api.tasks.CacheableTask
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.util.Properties
import javax.imageio.ImageIO
import javax.xml.stream.XMLOutputFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
}

val brandingFile = rootProject.layout.projectDirectory.file("config/branding.properties")
val branding = Properties().apply { load(providers.fileContents(brandingFile).asText.get().reader()) }
val multiAbiRelease = providers.gradleProperty("palinMultiAbiRelease").map(String::toBooleanStrict).orElse(false)
val releaseConfig = rootProject.layout.projectDirectory.file("config/release.properties")
val localReviewModel = rootProject.layout.projectDirectory.file("app/src/debug/assets/palin.pack")
val brandingIconFile = rootProject.layout.projectDirectory.file(
    requireNotNull(branding.getProperty("APP_ICON")?.trim()?.takeIf(String::isNotEmpty)) {
        "config/branding.properties must contain APP_ICON"
    },
)
val appVersionName = requireNotNull(branding.getProperty("APP_VERSION_NAME")?.trim()?.takeIf(String::isNotEmpty)) {
    "config/branding.properties must contain APP_VERSION_NAME"
}
val appVersionCode = requireNotNull(branding.getProperty("APP_VERSION_CODE")?.trim()?.toIntOrNull()) {
    "config/branding.properties must contain an integer APP_VERSION_CODE"
}
require(appVersionCode in 1..2_100_000_000) {
    "APP_VERSION_CODE must be between 1 and 2100000000"
}

android {
    namespace = "org.persiansms.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "org.persiansms.app"
        minSdk = 24
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "org.persiansms.app.sms.SmsRegressionInstrumentation"
        buildConfigField("boolean", "PALIN_REVIEW_MODEL", "false")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    if (multiAbiRelease.get()) {
        val releaseProperties = Properties().apply { load(providers.fileContents(releaseConfig).asText.get().reader()) }
        splits {
            abi {
                isEnable = true
                reset()
                include(*releaseProperties.getProperty("RELEASE_ABIS").split(',').toTypedArray())
                isUniversalApk = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("boolean", "PALIN_REVIEW_MODEL", providers.fileContents(localReviewModel).asBytes.isPresent.toString())
            val revision = providers.exec {
                workingDir(rootDir)
                commandLine("git", "rev-parse", "--short=12", "HEAD")
                isIgnoreExitValue = true
            }.standardOutput.asText.get().trim().takeIf { it.matches(Regex("[0-9a-f]{7,12}")) } ?: "unavailable"
            buildConfigField("String", "PERF_REVISION", "\"$revision\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

androidComponents {
    if (multiAbiRelease.get()) {
        beforeVariants(selector().withBuildType("debug")) { it.enable = false }
    }
    onVariants { variant ->
        val branding = tasks.register<GenerateBranding>("generate${variant.name.replaceFirstChar(Char::uppercaseChar)}Branding") {
            config.set(brandingFile)
            icon.set(brandingIconFile)
            debug.set(variant.buildType == "debug")
            outputDirectory.set(layout.buildDirectory.dir("generated/branding/${variant.name}"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(branding, GenerateBranding::outputDirectory)
    }
}

@CacheableTask
abstract class GenerateBranding : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val config: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val icon: RegularFileProperty

    @get:Input
    abstract val debug: Property<Boolean>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val properties = Properties()
        config.get().asFile.reader(Charsets.UTF_8).use(properties::load)
        fun name(key: String): String {
            val name = properties.getProperty(key)?.trim()
            require(!name.isNullOrEmpty() && name.none(Char::isISOControl)) {
                "config/branding.properties must contain a single-line $key"
            }
            return name
        }
        val prefix = if (debug.get()) "DEBUG_" else ""
        val english = name("${prefix}APP_NAME_EN")
        val persian = name("${prefix}APP_NAME_FA")
        writeNames("values", mapOf(
            "app_name" to english,
            "app_name_launcher_fa" to persian,
            "app_name_launcher_en" to english,
        ))
        writeNames("values-fa", mapOf("app_name" to persian))
        writeIcons()
    }

    private fun writeIcons() {
        val source = icon.get().asFile
        val artwork = requireNotNull(ImageIO.read(source)) { "APP_ICON must point to a readable PNG" }
        require(source.extension.equals("png", ignoreCase = true) && artwork.width == artwork.height && artwork.colorModel.hasAlpha()) {
            "APP_ICON must be a square PNG with transparency"
        }
        val output = outputDirectory.dir("drawable-xxxhdpi").get().asFile.apply { mkdirs() }
        val size = minOf(artwork.width, 432)
        val icon = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val graphics = icon.createGraphics()
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            graphics.drawImage(artwork, 0, 0, size, size, null)
        } finally {
            graphics.dispose()
        }
        check(ImageIO.write(icon, "png", output.resolve("ic_launcher_art.png")))

        val pixels = icon.getRGB(0, 0, size, size, null, 0, size)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val red = (pixel ushr 16) and 255
            val green = (pixel ushr 8) and 255
            val blue = pixel and 255
            val brightness = minOf(red, green, blue)
            val opacity = ((brightness - 170) * 255 / 55).coerceIn(0, 255)
            val alpha = (pixel ushr 24) * opacity / 255
            pixels[index] = (alpha shl 24) or 0x00FFFFFF
        }
        val monochrome = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        monochrome.setRGB(0, 0, size, size, pixels, 0, size)
        check(ImageIO.write(monochrome, "png", output.resolve("ic_mark.png")))
    }

    private fun writeNames(directory: String, names: Map<String, String>) {
        val output = outputDirectory.file("$directory/branding.xml").get().asFile
        output.parentFile.mkdirs()
        output.writer(Charsets.UTF_8).use { stream ->
            val xml = XMLOutputFactory.newFactory().createXMLStreamWriter(stream)
            try {
                xml.writeStartDocument("UTF-8", "1.0")
                xml.writeStartElement("resources")
                for ((resource, name) in names) {
                    xml.writeStartElement("string")
                    xml.writeAttribute("name", resource)
                    xml.writeAttribute("formatted", "false")
                    if (resource != "app_name") xml.writeAttribute("translatable", "false")
                    val escapedName = name.replace("\\", "\\\\").replace("\"", "\\\"")
                    xml.writeCharacters("\"$escapedName\"")
                    xml.writeEndElement()
                }
                xml.writeEndElement()
                xml.writeEndDocument()
            } finally {
                xml.close()
            }
        }
    }
}

val ktlint = configurations.create("ktlint") {
    isCanBeConsumed = false
}

val patchedGuava = libs.versions.guavaPatched.get()
val patchedLogback = libs.versions.logbackPatched.get()
val patchedCommonsLang = libs.versions.commonsLangPatched.get()
val patchedHttpClient = libs.versions.httpclientPatched.get()
val patchedBouncyCastle = libs.versions.bouncyCastlePatched.get()

configurations.configureEach {
    val guavaVariant = if (name == "androidLintTool" || name.contains("ksp", ignoreCase = true)) "jre" else "android"
    resolutionStrategy.eachDependency {
        val version = when ("${requested.group}:${requested.name}") {
            "com.google.guava:guava" -> "$patchedGuava-$guavaVariant"
            "ch.qos.logback:logback-classic", "ch.qos.logback:logback-core" -> patchedLogback
            "org.apache.commons:commons-lang3" -> patchedCommonsLang
            "org.apache.httpcomponents:httpclient" -> patchedHttpClient
            "org.bouncycastle:bcpkix-jdk18on", "org.bouncycastle:bcprov-jdk18on", "org.bouncycastle:bcutil-jdk18on" ->
                patchedBouncyCastle
            else -> null
        }
        if (version != null) useVersion(version)
    }
}

dependencyLocking {
    lockAllConfigurations()
}

tasks.register<JavaExec>("ktlintCheck") {
    group = "verification"
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    workingDir = rootDir
    args("app/src/**/*.kt", "**/*.gradle.kts", "!**/build/**", "!**/node_modules/**")
}

tasks.register<JavaExec>("ktlintFormat") {
    group = "formatting"
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    workingDir = rootDir
    args("--format", "app/src/**/*.kt", "**/*.gradle.kts", "!**/build/**", "!**/node_modules/**")
}

dependencies {
    testImplementation(libs.junit)
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.appcompat)
    implementation(libs.compose.animation)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.emoji2.picker)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.datastore.preferences)
    implementation(libs.coroutines.android)
    implementation(libs.room.runtime)
    implementation(libs.paging.common)
    implementation(libs.paging.compose)
    ksp(libs.room.compiler)
    debugImplementation(libs.compose.preview)
    debugImplementation(libs.compose.tooling)
    add(ktlint.name, libs.ktlint)
}
