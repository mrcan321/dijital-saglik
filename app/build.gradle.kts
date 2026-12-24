import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Firebase ayarı repoda durmaz. Dosya yoksa proje yine derlenir, uygulama "Firebase ayarı yok" der.
// Play sürümünün Firebase projesi ayrıdır: yabancıların verisi ve kotası aileninkine karışmaz.
val familyFirebase = file("google-services.json").exists()
val playFirebase = file("src/play/google-services.json").exists()
if (familyFirebase || playFirebase) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
    tasks.matching { it.name.startsWith("process") && it.name.endsWith("GoogleServices") }.configureEach {
        enabled = if (name.startsWith("processPlay")) playFirebase else familyFirebase
    }
}

val keystoreProperties = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

// Play'e yükleme imzası. araclar/play-ayarlari.mjs, PLAY_AYARLARI gizli bilgisinden yazar.
val playKeystore = rootProject.file("play-keystore.properties").takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

/** Robolectric'in Android imajını Gradle indirir ve saklar; testler sırasında indirilince ağ hatası testleri düşürüyordu. */
val robolectricAndroid: Configuration by configurations.creating { isTransitive = false }
val androidImage = tasks.register<Sync>("robolectricAndroidImage") {
    from(robolectricAndroid)
    into(layout.buildDirectory.dir("robolectric"))
}

android {
    namespace = "io.github.mrcan321.dijitalsaglik"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.mrcan321.dijitalsaglik"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        // Geliştirme: ./gradlew assembleDebug -PfirebaseEmulator=10.0.2.2
        val emulator = providers.gradleProperty("firebaseEmulator").getOrElse("")
        buildConfigField("String", "FIREBASE_EMULATOR_HOST", "\"$emulator\"")

        // Harita karoları. Başka bir sunucu için: -PkaroAdresi=https://sunucu/{z}/{x}/{y}.png
        val tiles = providers.gradleProperty("karoAdresi").getOrElse("https://tile.openstreetmap.org/{z}/{x}/{y}.png")
        buildConfigField("String", "TILE_URL", "\"$tiles\"")
        buildConfigField("boolean", "PLAY", "false")
    }

    flavorDimensions += "rol"
    productFlavors {
        // Denetlenen telefon (aynı zamanda yönetici de olabilir). testOnly olduğu için yalnızca
        // "adb install -t" ile kurulur; bu sayede acil ADB çıkışı çalışır.
        create("denetlenen") {
            dimension = "rol"
            buildConfigField("boolean", "CAN_BE_SUPERVISED", "true")
        }
        // Yalnızca yönetici olacak telefon. Dosyaya dokunarak kurulabilir.
        create("yonetici") {
            dimension = "rol"
            buildConfigField("boolean", "CAN_BE_SUPERVISED", "false")
        }
        // Google Play'de yayınlanan, yalnızca ebeveyn ve çocuk arasında çalışan sürüm: docs/play.md
        create("play") {
            dimension = "rol"
            applicationId = "io.github.mrcan321.dijitalsaglik.ebeveyn"
            minSdk = 31
            targetSdk = 36
            // Play her yüklemede daha büyük bir sayı ister; GitHub'daki "Play" işi kendi sıra numarasını verir.
            versionCode = providers.gradleProperty("surumKodu").map(String::toInt).getOrElse(1)
            buildConfigField("boolean", "CAN_BE_SUPERVISED", "true")
            buildConfigField("boolean", "PLAY", "true")
        }
    }

    // Device Owner ile çalışan kısım; aile sürümünün iki çeşidinde de aynıdır.
    listOf("denetlenen", "yonetici").forEach { sourceSets.getByName(it).kotlin.srcDir("src/aile/kotlin") }

    if (keystoreProperties != null) {
        signingConfigs {
            create("aile") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
        buildTypes.configureEach { signingConfig = signingConfigs.getByName("aile") }
    }

    if (playKeystore != null) {
        val upload = signingConfigs.create("play") {
            storeFile = rootProject.file(playKeystore.getProperty("storeFile"))
            storePassword = playKeystore.getProperty("storePassword")
            keyAlias = playKeystore.getProperty("keyAlias")
            keyPassword = storePassword
        }
        androidComponents.onVariants(androidComponents.selector().withName("playRelease")) { it.signingConfig.setConfig(upload) }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Robolectric: Android parçalarını (algılayıcı, Device Owner) telefonsuz sınamak için.
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.dependsOn(androidImage)
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty("robolectric.dependency.dir", androidImage.get().destinationDir.path)
        }
    }

    lint {
        // Aile sürümü ADB ile kurulur, Play Store kuralları onu bağlamaz. Play sürümü bu izinleri istemez.
        disable += setOf("QueryAllPackagesPermission", "BatteryLife", "OldTargetApi")
    }
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}

dependencies {
    implementation(project(":core"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.work)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.view)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    "playImplementation"(libs.firebase.appcheck.playintegrity)

    testImplementation(kotlin("test-junit"))
    testImplementation(libs.robolectric)
    robolectricAndroid(libs.robolectric.android)
}
