package com.luzlinis.tv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** En qué punto está la instalación del ayudante. */
internal enum class FaseAyudante { REPOSO, INSTALANDO, ERROR }

@Immutable
internal data class EstadoAyudante(
    val fase: FaseAyudante = FaseAyudante.REPOSO,
    /** El motivo de un error o un aviso, para enseñárselo a la persona. */
    val mensaje: String = "",
)

/**
 * El ayudante «Mantener inicio»: una app diminuta aparte («LUZLINIS Inicio», módulo «inicio» del proyecto) que lleva el
 * servicio de Accesibilidad que vuelve a abrir LUZLINIS cuando la TV abre su inicio de fábrica.
 *
 * ¿Por qué no va dentro de LUZLINIS? Android 13 y posteriores bloquean el interruptor de Accesibilidad de las apps que se
 * instalaron a mano (con Downloader, un USB o un navegador): el interruptor se apaga solo, y en Android TV no hay ningún botón
 * para quitar ese bloqueo. Ese bloqueo se apunta al instalar la app, según cómo se instaló. LUZLINIS lleva el ayudante
 * dentro (en sus «assets») y lo instala con el instalador de Android sin decirle que viene de un archivo suelto,
 * así que el ayudante no queda bloqueado y se puede encender.
 *
 * Seguridad: el instalador de Android exige que el archivo sea justo ese paquete (com.luzlinis.tv.inicio), nada se
 * instala sin que la persona lo confirme en la ventana de Android, y la puerta que usa LUZLINIS para pedirle una pausa al
 * ayudante solo contesta a apps con la misma firma.
 */
internal object Ayudante {
    private const val TAG = "LuzAyudante"

    const val PAQUETE = "com.luzlinis.tv.inicio"
    const val SERVICIO = "com.luzlinis.tv.inicio.InicioFijoService"
    const val ACCION_RESULTADO = "com.luzlinis.tv.RESULTADO_AYUDANTE"

    private const val AUTORIDAD = "com.luzlinis.tv.inicio.estado"
    private const val ASSET = "LUZLINIS-Inicio.apk"
    private const val ARCHIVO = "LUZLINIS-Inicio.apk"

    /** El «versionCode» del ayudante que lleva esta versión de LUZLINIS (el de inicio/build.gradle.kts). */
    private const val VERSION = 1L
    private const val ESPERA_INSTALACION_MS = 90_000L

    /** Lo que enseña el panel. Se conserva mientras la app siga abierta, aunque se cierre el panel o se vaya a Ajustes. */
    var estado by mutableStateOf(EstadoAyudante())
        private set

    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var sesion = -1
    private var instalandoDesde = 0L

    // ---------------------------------------------------------------- estado

    /** ¿Está instalado el ayudante (en la versión que lleva esta LUZLINIS o una más nueva)? */
    @Suppress("DEPRECATION")
    fun instalado(c: Context): Boolean = try {
        val info = c.packageManager.getPackageInfo(PAQUETE, 0)
        val codigo = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        codigo >= VERSION
    } catch (e: Exception) {
        false
    }

    /** true si el servicio del ayudante está encendido en Accesibilidad. */
    fun servicioActivado(c: Context): Boolean = try {
        val cr = c.contentResolver
        val encendida = Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        val lista = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val propio = ComponentName(PAQUETE, SERVICIO)
        encendida && lista != null && lista.split(':').any { ComponentName.unflattenFromString(it) == propio }
    } catch (e: Exception) {
        false
    }

    /** Al abrir el apartado «Activar»: se olvidan avisos viejos (un error de otra vez, una instalación que ya terminó o se perdió). */
    fun alAbrirPanel(c: Context) {
        val e = estado
        val perdida = e.fase == FaseAyudante.INSTALANDO && System.currentTimeMillis() - instalandoDesde >= ESPERA_INSTALACION_MS
        if (e.fase == FaseAyudante.ERROR || perdida || (e.fase == FaseAyudante.INSTALANDO && instalado(c))) {
            estado = EstadoAyudante()
        }
    }

    // ---------------------------------------------------------------- instalar

    /**
     * Instala el ayudante con una sesión del instalador de Android: Android pide su confirmación en pantalla y avisa del
     * resultado a [ResultadoAyudante]. No hace falta internet: el ayudante viene dentro de LUZLINIS.
     */
    fun instalar(c: Context, forzar: Boolean = false) {
        val app = c.applicationContext
        // Pulsar dos veces seguidas no abre dos instalaciones; «Reintentar» (forzar) sí empieza de nuevo.
        if (!forzar && estado.fase == FaseAyudante.INSTALANDO && System.currentTimeMillis() - instalandoDesde < ESPERA_INSTALACION_MS) return
        if (!Actualizador.puedeInstalar(app)) {
            estado = EstadoAyudante(FaseAyudante.ERROR, "Falta el permiso «Instalar apps desconocidas» para LUZLINIS.")
            return
        }
        estado = EstadoAyudante(FaseAyudante.INSTALANDO, "")
        instalandoDesde = System.currentTimeMillis()
        ambito.launch {
            try {
                withContext(Dispatchers.IO) { lanzarInstalacion(app) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "no se pudo empezar la instalación: ${e.javaClass.simpleName}: ${e.message}")
                estado = EstadoAyudante(
                    FaseAyudante.ERROR,
                    "No se pudo empezar la instalación del ayudante (${e.javaClass.simpleName}). Prueba otra vez.",
                )
            }
        }
    }

    /** Fuera del hilo principal: abre una sesión del instalador, le pasa el archivo del ayudante y pide instalarlo. */
    private fun lanzarInstalacion(app: Context) {
        val instalador = app.packageManager.packageInstaller
        val anterior = sesion
        if (anterior >= 0) runCatching { instalador.abandonSession(anterior) }
        val parametros = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        // Android comprueba que el archivo es de este paquete: si no lo fuera, la instalación se rechaza.
        parametros.setAppPackageName(PAQUETE)
        // IMPORTANTE: aquí NO se llama a setPackageSource(). Android marca como «bloqueadas» (ajustes restringidos) las apps
        // cuyo origen es un archivo local o descargado; sin decir el origen, el ayudante queda sin bloquear.
        val id = instalador.createSession(parametros)
        sesion = id
        Log.i(TAG, "sesión de instalación $id")
        try {
            instalador.openSession(id).use { s ->
                app.assets.open(ASSET).use { entrada ->
                    s.openWrite(ARCHIVO, 0L, -1L).use { salida ->
                        entrada.copyTo(salida)
                        s.fsync(salida)
                    }
                }
                val aviso = Intent(app, ResultadoAyudante::class.java).setAction(ACCION_RESULTADO)
                // Android rellena el aviso con el resultado, así que tiene que poder modificarse; y desde Android 14
                // eso solo se permite si el aviso es explícito (lleva el nombre del receptor), como este.
                var banderas = PendingIntent.FLAG_UPDATE_CURRENT
                if (Build.VERSION.SDK_INT >= 31) banderas = banderas or PendingIntent.FLAG_MUTABLE
                val pendiente = PendingIntent.getBroadcast(app, id, aviso, banderas)
                s.commit(pendiente.intentSender)
            }
        } catch (e: Exception) {
            runCatching { instalador.abandonSession(id) }
            sesion = -1
            throw e
        }
    }

    /** Lo que Android contesta tras pedirle la instalación (llega a [ResultadoAyudante]). */
    fun alRecibirResultado(app: Context, intento: Intent) {
        val resultado = intento.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val detalle = intento.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val id = intento.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        Log.i(TAG, "Android responde: estado=$resultado sesion=$id detalle=${detalle ?: "-"}")
        // Un aviso de una sesión que ya se abandonó no cuenta.
        if (sesion >= 0 && id >= 0 && id != sesion) return
        when (resultado) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmar = intentDeConfirmacion(intento)
                if (confirmar == null) {
                    terminarConFallo("Android no mostró su ventana de confirmación.")
                    return
                }
                try {
                    app.startActivity(confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    Log.i(TAG, "se abrió la ventana de confirmación de Android")
                } catch (e: Exception) {
                    Log.w(TAG, "no se pudo abrir la ventana de confirmación: ${e.javaClass.simpleName}")
                    terminarConFallo("No se pudo abrir la ventana de confirmación de Android.")
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                sesion = -1
                Log.i(TAG, "ayudante instalado")
                estado = EstadoAyudante(FaseAyudante.REPOSO, "")
            }
            PackageInstaller.STATUS_FAILURE_ABORTED ->
                terminarConFallo("Cancelaste la instalación. Puedes volver a intentarlo.")
            PackageInstaller.STATUS_FAILURE_BLOCKED ->
                terminarConFallo("Android bloqueó la instalación. Mira el permiso «Instalar apps desconocidas» de LUZLINIS" + sufijo(detalle))
            PackageInstaller.STATUS_FAILURE_STORAGE ->
                terminarConFallo("No hay espacio suficiente en la TV para instalar el ayudante" + sufijo(detalle))
            PackageInstaller.STATUS_FAILURE_CONFLICT ->
                terminarConFallo("Android dice que el ayudante choca con otra app instalada (otra firma)" + sufijo(detalle))
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                terminarConFallo("El ayudante no es compatible con esta TV" + sufijo(detalle))
            PackageInstaller.STATUS_FAILURE_INVALID ->
                terminarConFallo("Android dice que el archivo del ayudante no es válido" + sufijo(detalle))
            else ->
                terminarConFallo("Android no pudo instalar el ayudante" + sufijo(detalle))
        }
    }

    private fun sufijo(detalle: String?): String = if (detalle.isNullOrBlank()) "." else " ($detalle)."

    private fun terminarConFallo(texto: String) {
        sesion = -1
        estado = EstadoAyudante(FaseAyudante.ERROR, texto)
    }

    @Suppress("DEPRECATION")
    private fun intentDeConfirmacion(intento: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) {
            intento.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intento.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        }

    // ---------------------------------------------------------------- hablar con el ayudante

    /** Abre la pantalla «Información de la app» del ayudante (en algunas TV trae «Permitir ajustes restringidos»). */
    fun abrirAjustes(c: Context): Boolean = if (!instalado(c)) false else try {
        c.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$PAQUETE"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (e: Exception) {
        Log.w(TAG, "no se pudo abrir los ajustes del ayudante: ${e.javaClass.simpleName}")
        false
    }

    /**
     * Le pide al ayudante que no abra LUZLINIS durante unos minutos (para poder ver el inicio de fábrica). Devuelve false
     * si el ayudante no está instalado o no contesta; en ese caso no hay nada que pausar.
     */
    fun pausar(c: Context, minutos: Int): Boolean = if (!instalado(c)) false else try {
        val extras = Bundle().apply { putInt("minutos", minutos) }
        val respuesta = c.contentResolver.call(Uri.parse("content://$AUTORIDAD"), "pausar", null, extras)
        val aceptada = respuesta?.getBoolean("ok", false) == true
        Log.i(TAG, "pausa de $minutos minutos: " + if (aceptada) "aceptada" else "rechazada")
        aceptada
    } catch (e: Exception) {
        Log.i(TAG, "el ayudante no contestó a la pausa: ${e.javaClass.simpleName}")
        false
    }
}

/** Recibe el resultado de la instalación del ayudante. Lo manda Android al «PendingIntent» de la sesión; ninguna otra app puede. */
class ResultadoAyudante : BroadcastReceiver() {
    override fun onReceive(contexto: Context, intento: Intent) {
        Ayudante.alRecibirResultado(contexto.applicationContext, intento)
    }
}
