plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.aynthor.tvsender"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aynthor.tvsender"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets {
        getByName("test") {
            java.setSrcDirs(listOf(rootProject.file("../../tests/mobile")))
        }
    }
    testOptions {
        unitTests.all {
            it.testLogging {
                events("passed", "failed", "skipped")
                showStandardStreams = false
            }
        }
    }
}

abstract class BundleTvApk : DefaultTask() {
    @get:InputFile
    abstract val apk: RegularFileProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun bundle() {
        apk.get().asFile.copyTo(assets.get().file("thor-tv.apk").asFile, overwrite = true)
    }
}

val bundleTvApk by tasks.registering(BundleTvApk::class) {
    dependsOn(":tv:assembleRelease")
    apk.set(project(":tv").layout.buildDirectory.file("outputs/apk/release/tv-release.apk"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(bundleTvApk, BundleTvApk::assets)
    }
}

dependencies {
    implementation("dev.mobile:dadb:2.0.0")
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
}
