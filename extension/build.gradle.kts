import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
}

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("keystore.properties")
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

val versionProps = Properties().apply {
    rootProject.file("version.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val appVersionName = providers.gradleProperty("account.versionName").getOrElse(versionProps.getProperty("versionName", "0.0.0"))
val appVersionCode = providers.gradleProperty("account.versionCode").getOrElse(versionProps.getProperty("versionCode", "0")).toInt()
val appBuildId = providers.gradleProperty("account.buildId").getOrElse(versionProps.getProperty("buildId", "0")).toInt()

android {
    namespace = "com.copy.account.sync"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.copy.account.sync"
        minSdk = 28
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("int", "BUILD_ID", "$appBuildId")
    }

    signingConfigs {
        create("release") {
            if (keystoreProperties.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystoreProperties.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        buildConfig = true
        compose = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    sourceSets["main"].kotlin.srcDirs(
        file("../shared/src/main/kotlin/com/copy/account/platform"),
        file("../shared/src/main/kotlin/com/copy/account/data/config"),
        file("../shared/src/main/kotlin/com/copy/account/data/model"),
    )
    sourceSets["main"].java.srcDirs(
        file("../shared/src/main/kotlin/com/copy/account/platform"),
        file("../shared/src/main/kotlin/com/copy/account/data/config"),
        file("../shared/src/main/kotlin/com/copy/account/data/model"),
    )
    sourceSets["main"].res.setSrcDirs(listOf("src/main/res"))
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.datastore.preferences)
    testImplementation(libs.junit)
}
