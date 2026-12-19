plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.navbridge"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.navbridge"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "com.example.navbridge.SecurityInstrumentation"

    }

    flavorDimensions += "connectivity"
    productFlavors {
        create("offline") {
            dimension = "connectivity"
            isDefault = true
        }
        create("online") { dimension = "connectivity" }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
    // Android supplies org.json on-device. Local JVM parser tests need a working implementation.
    add("testOnlineImplementation", "org.json:json:20240303")
}

// Exercise the artifact that Android actually packages, including permissions added by dependencies.
androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    val manifest = variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST)
    val variantName = variant.name.replaceFirstChar { it.uppercase() }
    val flavor = variant.flavorName
    tasks.withType<Test>().configureEach {
        if (name == "test${variantName}UnitTest") {
            systemProperty("navbridge.flavor", flavor.orEmpty())
            inputs.file(manifest)
            systemProperty("navbridge.mergedManifest", manifest.get().asFile.absolutePath)
        }
    }
}
