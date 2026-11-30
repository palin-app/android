import org.gradle.api.tasks.CacheableTask
import java.util.Properties
import javax.xml.stream.XMLOutputFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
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
        versionCode = 1
        versionName = "1.0.0"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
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
    onVariants { variant ->
        val branding = tasks.register<GenerateBranding>("generate${variant.name.replaceFirstChar(Char::uppercaseChar)}Branding") {
            config.set(rootProject.layout.projectDirectory.file("config/branding.properties"))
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

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val properties = Properties()
        config.get().asFile.reader(Charsets.UTF_8).use(properties::load)
        for ((directory, key) in mapOf("values" to "APP_NAME_EN", "values-fa" to "APP_NAME_FA")) {
            val name = properties.getProperty(key)?.trim()
            require(!name.isNullOrEmpty() && name.none(Char::isISOControl)) {
                "config/branding.properties must contain a single-line $key"
            }
            writeName(directory, name)
        }
    }

    private fun writeName(directory: String, name: String) {
        val output = outputDirectory.file("$directory/branding.xml").get().asFile
        output.parentFile.mkdirs()
        output.writer(Charsets.UTF_8).use { stream ->
            val xml = XMLOutputFactory.newFactory().createXMLStreamWriter(stream)
            try {
                xml.writeStartDocument("UTF-8", "1.0")
                xml.writeStartElement("resources")
                xml.writeStartElement("string")
                xml.writeAttribute("name", "app_name")
                xml.writeAttribute("formatted", "false")
                val escapedName = name.replace("\\", "\\\\").replace("\"", "\\\"")
                xml.writeCharacters("\"$escapedName\"")
                xml.writeEndElement()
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
