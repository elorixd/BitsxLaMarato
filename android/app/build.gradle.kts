plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "cat.bitsxlamarato.emday"
    compileSdk = 35

    defaultConfig {
        applicationId = "cat.bitsxlamarato.emday"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
        // Emulador d'Android -> el teu portàtil. Amb un mòbil real, posa la IP del portàtil (mateixa wifi).
        buildConfigField("String", "API_BASE_URL", "\"http://10.0.2.2:8000/\"")
        buildConfigField("String", "PATIENT_ID", "\"P001\"")
    }

    // Dues apps del mateix projecte: la del pacient i la de l'equip clínic.
    // A Android Studio: Build > Select Build Variant > pacientDebug o metgeDebug.
    flavorDimensions += "rol"
    productFlavors {
        create("pacient") {
            dimension = "rol"
            buildConfigField("String", "ROLE", "\"patient\"")
        }
        create("metge") {
            dimension = "rol"
            applicationIdSuffix = ".metge"   // s'instal·la al costat de la del pacient
            versionNameSuffix = "-metge"
            buildConfigField("String", "ROLE", "\"clinician\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")

    // Xarxa: Retrofit + Gson (JSON -> data classes)
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
