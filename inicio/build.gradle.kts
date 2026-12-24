// «LUZLINIS Inicio»: el ayudante de «Mantener inicio». Es una app diminuta aparte (sin pantalla) que solo lleva el servicio
// de Accesibilidad. LUZLINIS la lleva dentro y la instala por su cuenta (ver Ayudante.kt en el módulo «app»).
//
// ¿Por qué aparte? Android 13 y posteriores bloquean el interruptor de Accesibilidad de las apps que se instalaron a mano
// (con Downloader, un USB o un navegador): es el bloqueo de «ajustes restringidos», y en Android TV no hay ningún botón para
// quitarlo. Ese bloqueo se apunta cuando se instala la app, y solo afecta a la que se instaló de esa manera. El ayudante lo
// instala LUZLINIS con el instalador de Android sin decirle de dónde viene el archivo, así que no queda bloqueado.
plugins {
    id("com.android.application")
}

android {
    namespace = "com.luzlinis.tv.inicio"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.luzlinis.tv.inicio"
        minSdk = 21
        targetSdk = 35
        // Fijo a propósito: el ayudante casi no cambia. Si algún día cambia, se sube este número y VERSION_AYUDANTE
        // de Ayudante.kt (módulo «app») para que LUZLINIS ofrezca instalar el nuevo.
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        // La misma clave de pruebas PÚBLICA que usa LUZLINIS (ver README). Con la misma firma, LUZLINIS es la única app
        // que puede pedirle al ayudante una pausa (ver PausaProvider).
        create("luzlinis") {
            storeFile = file("../app/luzlinis.keystore")
            storePassword = "luzlinis"
            keyAlias = "luzlinis"
            keyPassword = "luzlinis"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("luzlinis")
        }
        debug {
            signingConfig = signingConfigs.getByName("luzlinis")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Evita que una advertencia de lint tumbe la compilación del APK.
        checkReleaseBuilds = false
        abortOnError = false
    }
}
