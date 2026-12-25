import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The key that signs a release is kept out of the repository. keystore.properties, beside this
// project's settings file and ignored by git, names it:
//   storeFile=/path/to/upload.jks   storePassword=…   keyAlias=…   keyPassword=…
// Without that file a release build still works but comes out unsigned.
val keystore = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "dev.leeboard"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.leeboard"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (keystore.containsKey("storeFile")) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    bundle {
        // The keyboard shows its own words in the language picked for the app, whatever the
        // phone's language is, so both languages must be installed together.
        language {
            enableSplit = false
        }
    }

    lint {
        // Anything lint finds fails the build, so the list stays empty.
        warningsAsErrors = true
        // Except what depends on the date and not on the code: a newer Gradle, library or
        // Android version coming out must not break a build that worked the day before.
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":engine"))

    testImplementation(kotlin("test-junit"))
    // The real org.json, so that tests can read the shipped assets the way the app does.
    testImplementation("org.json:json:20261213")
}

// The unit tests read the shipped assets and the tagger's test sets: rerun them when those change.
tasks.withType<Test>().configureEach {
    inputs.dir("src/main/assets")
    inputs.dir(rootProject.file("tagger/data"))
}
