plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// En GitHub Actions cada compilación tiene un número distinto: así cada APK nuevo
// se puede instalar encima del anterior sin desinstalar.
val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

// Aquí se deja el APK del ayudante «Mantener inicio» antes de empaquetar LUZLINIS (ver más abajo).
val carpetaAyudante = layout.buildDirectory.dir("generated/ayudante/assets")

android {
    namespace = "com.luzlinis.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.luzlinis.tv"
        minSdk = 21
        targetSdk = 35
        versionCode = runNumber
        versionName = "0.3.$runNumber"
    }

    signingConfigs {
        // Clave de pruebas PÚBLICA (está en el repositorio, ver README).
        // Sirve para instalar en tu TV y actualizar; no vale para Google Play.
        create("luzlinis") {
            storeFile = file("luzlinis.keystore")
            storePassword = "luzlinis"
            keyAlias = "luzlinis"
            keyPassword = "luzlinis"
        }
    }

    buildTypes {
        release {
            // La versión release es bastante más rápida que la debug: el código se
            // optimiza y se quita lo que no se usa. Es lo que se publica.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("luzlinis")
        }
        debug {
            signingConfig = signingConfigs.getByName("luzlinis")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        // Evita que una advertencia de lint tumbe la compilación del APK.
        checkReleaseBuilds = false
        abortOnError = false
    }

    // El APK del ayudante «Mantener inicio» (módulo «:inicio») va dentro de LUZLINIS, en esta carpeta de «assets».
    sourceSets.getByName("main").assets.srcDir(carpetaAyudante.get().asFile)
}

// ---------------------------------------------------------------------------------------------------------------
// El ayudante «Mantener inicio». Android bloquea el interruptor de Accesibilidad de las apps que se instalaron a mano
// (con Downloader, un USB o un navegador), y en Android TV no hay ningún botón para quitar ese bloqueo. Por eso el
// servicio vive en una app diminuta aparte, que LUZLINIS instala por su cuenta con el instalador de Android (ver
// Ayudante.kt): así no queda bloqueada. Su APK se compila antes que LUZLINIS y se copia a los «assets».
// ---------------------------------------------------------------------------------------------------------------
val copiarAyudante = tasks.register<Copy>("copiarAyudante") {
    dependsOn(":inicio:assembleRelease")
    from(rootProject.file("inicio/build/outputs/apk/release")) {
        include("*.apk")
        rename { "LUZLINIS-Inicio.apk" }
    }
    into(carpetaAyudante)
}

// Los «assets» se juntan en las tareas «merge…Assets»: antes de eso tiene que estar copiado el APK del ayudante.
tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("Assets")) dependsOn(copiarAyudante)
}

dependencies {
    // El BOM fija versiones compatibles entre sí de todas las librerías de Compose.
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.runtime:runtime")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation-core")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    // Reproductor de los canales por internet (emisiones HLS .m3u8).
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
}
