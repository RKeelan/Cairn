// The watch app: the list, and a tap to tick an item off or back on. It gets the list from the phone app, through :link, and talks to nothing
// else.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.kover)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.play.publisher)
}

android {
    namespace = "com.rkeelan.cairn.wear"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // The phone app has the same application ID, which the Wearable Data Layer requires of the two ends of a link.
        applicationId = "com.rkeelan.cairn"
        targetSdk = 37
    }

    productFlavors {
        named("dev") {
            applicationIdSuffix = ".dev"
        }
    }

    buildFeatures {
        compose = true
    }
}

// The internal testing track of Play's Wear OS form factor, which Play keeps apart from the phone app's tracks. The root build.gradle.kts sets
// the rest of what publishing needs, for both apps.
play {
    track = "wear:internal"
}

// The root build.gradle.kts sets the rest, for both apps.
baselineProfile {
    // The flavours share their code, so the dev flavour, which gets its list from the phone app's dev flavour, generates the profile for both.
    variants {
        create("devRelease") {
            from(project(":baselineprofile:wear"))
        }
    }
}

dependencies {
    implementation(project(":link"))
    implementation(libs.kotlinx.coroutines.android)
    // Installs the profile on first launch when the app is installed without Play or a Gradle install to do it.
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.wear.compose.material3)
    implementation(libs.androidx.wear.compose.foundation)
    implementation(libs.play.services.wearable)
    implementation(libs.androidx.wear.tiles)
    implementation(libs.androidx.wear.protolayout)
    implementation(libs.androidx.wear.protolayout.material3)
    implementation(libs.androidx.core)
    implementation(libs.androidx.wear.ongoing)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
