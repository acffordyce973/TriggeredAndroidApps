plugins {
	alias(libs.plugins.android.library)
	alias(libs.plugins.compose.compiler)
	alias(libs.plugins.kotlin.serialization)
}

android {
	namespace = "com.antigravity.triggeredcore"
	compileSdk = 36

	defaultConfig {
		minSdk = 24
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

	testOptions {
		unitTests.isReturnDefaultValues = true
	}
}

kotlin {
	jvmToolchain(17)
}

dependencies {
	val objComposeBom = platform(libs.androidx.compose.bom)
	implementation(objComposeBom)

	implementation(libs.androidx.core.ktx)
	implementation(libs.androidx.activity.compose)
	implementation(libs.androidx.compose.ui)
	implementation(libs.androidx.compose.ui.tooling.preview)
	implementation(libs.androidx.compose.material3)
	implementation(libs.androidx.compose.material.icons.extended)
	implementation(libs.androidx.webkit)
	implementation(libs.play.services.location)
	implementation(libs.kotlinx.serialization.json)

	testImplementation(libs.junit)
	testImplementation(libs.kotlinx.coroutines.test)
}
