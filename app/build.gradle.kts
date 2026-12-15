import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val selfUpdate = providers.gradleProperty("selfUpdate").orNull?.toBoolean() ?: true

android {
    namespace = "com.d4vram.feedvault"
    compileSdk = 37
    // Traducción en el dispositivo (D-050): libfeedvault_translate.so se compila aquí desde src/main/cpp
    // (submódulos slimt y zstd). La receta de F-Droid fija el mismo NDK (`ndk: r27`).
    ndkVersion = "27.0.12077973"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }

    defaultConfig {
        applicationId = "io.github.d4vram369.feedvault"
        manifestPlaceholders["appLabel"] = "@string/app_name"
        manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "1.8.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // -Pabi=arm64-v8a: solo esa arquitectura. Con Python de yt-dlp (fdroid) el APK universal pasa de 60 MB.
        // ponytail: APK por ABI con versionCode propio cuando toque el release (D-021, scripts/release.sh).
        providers.gradleProperty("abi").orNull?.let { ndk { abiFilters += it.split(",") } }
        externalNativeBuild {
            cmake {
                // Solo nuestra .so: sin esto AGP compila también las herramientas de sentencepiece (spm_train…).
                targets += "feedvault_translate"
                // Optimizada también en debug: a -O0 una traducción tarda segundos en vez de décimas.
                arguments += "-DCMAKE_BUILD_TYPE=Release"
            }
        }

        // API de Reddit: client_id de una «installed app» (sin secreto) desde local.properties, fuera de git.
        // Sin él, Reddit va por la vía anónima (.json → oEmbed).
        val local = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use { load(it) } }
        buildConfigField("String", "REDDIT_CLIENT_ID", "\"${local.getProperty("reddit.clientId", "")}\"")
        // Actualización automática de yt-dlp (fdroid): activada en GitHub; la receta de F-Droid pasa -PytdlpAutoUpdate=false (D-021).
        buildConfigField("boolean", "YTDLP_AUTO_UPDATE", providers.gradleProperty("ytdlpAutoUpdate").orNull?.toBoolean()?.toString() ?: "true")
        // Actualizador propio (D-047): activo en la build de GitHub; la receta de F-Droid pasa -PselfUpdate=false
        // y entonces no hay ni comprobación ni permiso de instalar (lo actualiza el cliente de F-Droid).
        buildConfigField("boolean", "SELF_UPDATE", selfUpdate.toString())
        buildConfigField("String", "REDDIT_USERNAME", "\"${local.getProperty("reddit.username", "")}\"")
    }

    // Misma app, dos tiendas: lo que cambia entre ellas vive SOLO en StoreCapabilities (src/<flavor>/).
    flavorDimensions += "store"
    productFlavors {
        create("fdroid") { dimension = "store" }
        create("play") { dimension = "store" }
    }
    // El permiso REQUEST_INSTALL_PACKAGES y el receptor del instalador solo entran en fdroid con el actualizador encendido.
    if (selfUpdate) sourceSets.getByName("fdroid").manifest.srcFile("src/fdroidSelfUpdate/AndroidManifest.xml")

    // Firma de release desde keystore.properties (fuera de git: storeFile, keyAlias, storePassword, keyPassword).
    // Sin ese archivo (servidor de F-Droid, clones) el APK de release sale sin firmar, que es lo que F-Droid espera.
    val keystore = rootProject.file("keystore.properties").takeIf { it.exists() }
        ?.let { f -> Properties().apply { f.reader().use { load(it) } } }
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // Con -Pdev la app se instala aparte ("FeedVault Dev") para no tocar la de uso diario.
    // -Pdev=<id> usa otro applicationId (p. ej. uno desechable para tests de UI).
    if (project.hasProperty("dev")) {
        val devId = (project.property("dev") as String).ifBlank { "io.github.d4vram369.feedvault.dev" }
        androidComponents {
            onVariants(selector().all()) {
                it.applicationId.set(devId)
                it.manifestPlaceholders.put("appLabel", "FeedVault Dev")
                it.manifestPlaceholders.put("appIcon", "@mipmap/ic_launcher_dev")
            }
        }
    }

    // F-Droid rechaza el bloque cifrado de metadatos de dependencias que añade Google.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // youtubedl-android ejecuta libpython.so desde la carpeta de librerías nativas: tienen que ir extraídas.
    packaging {
        jniLibs { useLegacyPackaging = true }
        // Bouncy Castle trae la misma licencia en sus tres jars: se queda una.
        resources { pickFirsts += listOf("META-INF/LICENSE.md", "META-INF/LICENSE.txt", "META-INF/NOTICE.md") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Declara los idiomas (carpetas values-xx) para Ajustes → Idiomas de aplicaciones.
    androidResources { generateLocaleConfig = true }

    testOptions { unitTests.isIncludeAndroidResources = true }
}

kotlin { jvmToolchain(17) }

// Clon sin submódulos (`git clone` sin --recursive): baja el código del motor (slimt, zstd) antes de
// compilar, en vez de fallar en CMake. Con los submódulos ya presentes (o en F-Droid) no hace nada.
val engineSource = file("src/main/cpp/slimt/CMakeLists.txt")
val initSubmodules by tasks.registering(Exec::class) {
    onlyIf { !engineSource.exists() }
    workingDir = rootDir
    commandLine("git", "submodule", "update", "--init", "--recursive")
}
tasks.named("preBuild") { dependsOn(initSubmodules) }

// Robolectric con Android SDK 36 exige Java 21 para ejecutar los tests; el código sigue compilando a Java 17.
tasks.withType<Test>().configureEach {
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }
}

ksp {
    // Esquema de Room versionado desde la v1: así cada migración futura se puede comprobar.
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    constraints {
        // Compose brings graphics-path transitively; 1.0.1 bundles a native library that triggers the 16 KB warning.
        implementation("androidx.graphics:graphics-path:1.1.0")
    }
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.transformer) // recomprimir vídeo a HEVC (Ajustes → Compresión)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    // Argon2id para la copia cifrada (.fvault). Solo bcprov: Java puro, libre, apto para F-Droid y Play.
    implementation(libs.bouncycastle.bcprov)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // yt-dlp solo en F-Droid y solo para vídeo (D-021). Sin el módulo ffmpeg: vídeo y audio separados los une AndroidAudioMuxer.
    "fdroidImplementation"(libs.youtubedl.android)
    // Firma GPG de cada yt-dlp descargado antes de usarlo (D-021).
    "fdroidImplementation"(libs.bouncycastle.bcpg)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
}
