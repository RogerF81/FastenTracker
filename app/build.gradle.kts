import com.android.build.api.artifact.SingleArtifact
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ------------------------------------------------------------------ Version & Build-Nummer
// Wie in 3.x: versionName = 4.0.0_JJJJMMTT_HHMM (Debug zusätzlich _debug), versionCode = JJJJMMTT.
// Die App zeigt BuildConfig.VERSION_NAME in den Einstellungen an.
val baseVersion = "4.0.0-beta.2"
val buildTime: LocalDateTime = LocalDateTime.now()
val buildStamp: String = buildTime.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))

// ------------------------------------------------------------------ Signierung
// Signierdaten liegen ausschließlich in der local.properties im Projektwurzelordner
// (nie committen, wird von Projekt-Updates nicht überschrieben):
//   signing.storeFile=C:/Users/<du>/keystores/meinkey.jks
//   signing.storePassword=...
//   signing.keyAlias=...
//   signing.keyPassword=...
// Die älteren Schlüssel FT_STORE_FILE / FT_STORE_PASSWORD / FT_KEY_ALIAS / FT_KEY_PASSWORD gehen weiterhin.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingProp(key: String, legacy: String): String? =
    localProps.getProperty(key)?.takeIf { it.isNotBlank() } ?: localProps.getProperty(legacy)?.takeIf { it.isNotBlank() }

val storeFilePath = signingProp("signing.storeFile", "FT_STORE_FILE")
val hasSigning = storeFilePath != null

android {
    namespace = "de.fasten.tracker.v4"
    // Compose 1.13 / Material 3 1.5 verlangen Plattform android-37.1 (AGP-9-Schreibweise)
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        // Derselbe Paketname wie 3.x: v4 installiert sich als Update darüber und übernimmt die Daten (data/LegacyImport.kt).
        // Voraussetzung: derselbe Signierschlüssel wie bei 3.x.
        applicationId = "de.fasten.tracker.intermittent.fasting"
        minSdk = 26
        targetSdk = 36
        versionCode = buildTime.format(DateTimeFormatter.ofPattern("yyyyMMdd")).toInt()
        versionName = "${baseVersion}_$buildStamp"
    }

    signingConfigs {
        if (hasSigning) create("release") {
            storeFile = file(storeFilePath!!)
            storePassword = signingProp("signing.storePassword", "FT_STORE_PASSWORD")
            keyAlias = signingProp("signing.keyAlias", "FT_KEY_ALIAS")
            keyPassword = signingProp("signing.keyPassword", "FT_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Ohne Signierdaten bricht der Release-Build ab (siehe unten) – nie still mit dem Debug-Schlüssel signieren,
            // sonst ließe sich die APK nicht als Update über 3.x installieren.
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            // Landet automatisch in BuildConfig.VERSION_NAME → z. B. 4.0.0_20261207_2155_debug.
            // Kein buildConfigField("VERSION_NAME") – das Feld erzeugt Gradle selbst, ein zweites bricht den Build ab.
            versionNameSuffix = "_debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Kein kotlinOptions-Block: Mit dem in AGP 9 eingebauten Kotlin folgt das JVM-Ziel automatisch compileOptions.
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

// Release ohne Signierdaten: klare Fehlermeldung statt einer unbrauchbaren APK
tasks.matching { it.name in setOf("assembleRelease", "bundleRelease", "packageRelease") }.configureEach {
    doFirst {
        if (!hasSigning) throw GradleException(
            "Release-Build ohne Signierdaten: signing.storeFile, signing.storePassword, signing.keyAlias und " +
                "signing.keyPassword in local.properties eintragen (derselbe Schlüssel wie bei 3.x)."
        )
    }
}

// ------------------------------------------------------------------ APK-Dateiname
// Nach jedem Build (auch „Build › Generate APKs“) liegt eine Kopie mit sprechendem Namen im Ordner apk/ des Projekts:
//   apk/FastenTracker_v4.0.0_20261207_2155.apk        (Release)
//   apk/FastenTracker_v4.0.0_20261207_2155_debug.apk  (Debug)
// Läuft über die öffentliche Artifacts-API, nicht über die interne VariantOutputImpl (unter AGP 9 nicht mehr verlässlich).
androidComponents {
    onVariants { variant ->
        val cap = variant.name.replaceFirstChar { it.uppercase() }
        val suffix = if (variant.buildType == "release") "" else "_${variant.name}"
        val apkName = "FastenTracker_v${baseVersion}_$buildStamp$suffix.apk"
        val copyApk = tasks.register<Copy>("copy${cap}Apk") {
            from(variant.artifacts.get(SingleArtifact.APK)) { include("*.apk") }
            into(rootProject.layout.projectDirectory.dir("apk"))
            rename { apkName }
        }
        tasks.matching { it.name == "assemble$cap" }.configureEach { finalizedBy(copyApk) }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Icons sind nicht mehr Teil der BOM → feste (letzte) Version
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("androidx.documentfile:documentfile:1.0.1")

    testImplementation("junit:junit:4.13.2")
}
