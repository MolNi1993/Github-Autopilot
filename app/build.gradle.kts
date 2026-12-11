import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

fun loadProperties(path: String): Properties? {
    val file = rootProject.file(path)
    if (!file.isFile) return null
    return Properties().apply { file.inputStream().use { load(it) } }
}

// Optional local files. Both are excluded from version control (see .gitignore):
//  - private-flavor.properties adds a second, locally defined edition of the app.
//  - signing/signing.properties points to the release keystores.
val localFlavor = loadProperties("private-flavor.properties")
val signing = loadProperties("signing/signing.properties")

android {
    namespace = "app.githubautopilot"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.githubautopilot"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    androidResources {
        localeFilters += listOf("en", "de", "zh", "hi", "es", "fr", "ar", "bn", "pt", "ru", "ur")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        fun register(name: String) {
            val props = signing ?: return
            val storePath = props.getProperty("$name.storeFile") ?: return
            create(name) {
                storeFile = rootProject.file("signing/$storePath")
                storePassword = props.getProperty("$name.storePassword")
                keyAlias = props.getProperty("$name.keyAlias")
                keyPassword = props.getProperty("$name.keyPassword")
            }
        }
        register("github")
        if (localFlavor != null) register(localFlavor.getProperty("flavorName", "local"))
    }

    flavorDimensions += "edition"
    productFlavors {
        create("github") {
            dimension = "edition"
            manifestPlaceholders["appLabel"] = "Github Autopilot"
            buildConfigField("String", "DEFAULT_LANGUAGE", "\"en\"")
            buildConfigField("boolean", "LANGUAGE_PICKER_ON_FIRST_START", "true")
            signingConfig = signingConfigs.findByName("github")
        }
        if (localFlavor != null) {
            val flavorName = localFlavor.getProperty("flavorName", "local")
            create(flavorName) {
                dimension = "edition"
                applicationIdSuffix = localFlavor.getProperty("applicationIdSuffix", ".local")
                manifestPlaceholders["appLabel"] = localFlavor.getProperty("appLabel", "Github Autopilot")
                buildConfigField("String", "DEFAULT_LANGUAGE", "\"${localFlavor.getProperty("defaultLanguage", "en")}\"")
                buildConfigField(
                    "boolean",
                    "LANGUAGE_PICKER_ON_FIRST_START",
                    localFlavor.getProperty("languagePickerOnFirstStart", "true"),
                )
                signingConfig = signingConfigs.findByName(flavorName)
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "1536m"
                // The screen tests write their pictures to app/build/outputs/roborazzi.
                it.systemProperty("roborazzi.test.record", "true")
            }
        }
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.kotlin_module", "okhttp3/internal/publicsuffix/NOTICE")
    }

    bundle {
        language {
            // The language is chosen inside the app, so all of them have to be installed.
            enableSplit = false
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
        warningsAsErrors = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.okhttp)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
