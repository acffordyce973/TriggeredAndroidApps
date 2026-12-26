import java.util.Properties
import java.io.File

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

val keystoreProperties = Properties()
val fileKeystoreProps = when {
	rootProject.file("keystore.properties").exists() -> rootProject.file("keystore.properties")
	file("keystore.properties").exists() -> file("keystore.properties")
	else -> null
}
if (fileKeystoreProps != null && fileKeystoreProps.exists()) {
	fileKeystoreProps.inputStream().use { keystoreProperties.load(it) }
}

val boolHasReleaseSigning = fileKeystoreProps != null
if (boolHasReleaseSigning) {
	require(listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all {
		!keystoreProperties.getProperty(it).isNullOrBlank()
	}) { "Release signing properties are incomplete." }
}

android {
	namespace = "com.antigravity.triggeredwallpaper"
	compileSdk = 36
	defaultConfig {
		applicationId = "com.antigravity.triggeredwallpaper"
		minSdk = 24
		targetSdk = 36
		versionCode = 183
		versionName = "1.8.3"
		testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
	}

	signingConfigs {
		create("release") {
			if (boolHasReleaseSigning) {
				val stringStoreFile = keystoreProperties.getProperty("storeFile")
				val fileStore = when {
					rootProject.file(stringStoreFile).exists() -> rootProject.file(stringStoreFile)
					else -> file(stringStoreFile)
				}
				storeFile = fileStore
				storePassword = keystoreProperties.getProperty("storePassword")
				keyAlias = keystoreProperties.getProperty("keyAlias")
				keyPassword = keystoreProperties.getProperty("keyPassword")
			}
		}
	}

	buildTypes {
		debug {
			if (boolHasReleaseSigning) signingConfig = signingConfigs.getByName("release")
		}
		release {
			isMinifyEnabled = false
			if (boolHasReleaseSigning) signingConfig = signingConfigs.getByName("release")
			proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
		}
	}

	lint {
		disable += "InvalidFragmentVersionForActivityResult"
	}
	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_17
		targetCompatibility = JavaVersion.VERSION_17
	}
	buildFeatures {
		compose = true
		aidl = false
		buildConfig = false
		shaders = false
	}

	packaging {
		resources {
			excludes += "/META-INF/{AL2.0,LGPL2.1}"
		}
	}
}

kotlin {
    jvmToolchain(17)
}

dependencies {
  implementation(project(":core"))

  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  // DocumentFile & SAF
  implementation(libs.androidx.documentfile)

  // Window Manager for Foldable posture
  implementation(libs.androidx.window)

  // Location & Geofencing
  implementation(libs.play.services.location)

  // WorkManager
  implementation(libs.androidx.work.runtime.ktx)

  // Serialization
  implementation(libs.kotlinx.serialization.json)

  // Extended Icons
  implementation(libs.androidx.compose.material.icons.extended)

  // Coil
  implementation(libs.coil.compose)

  // AndroidX WebKit
  implementation("androidx.webkit:webkit:1.12.1")
}
