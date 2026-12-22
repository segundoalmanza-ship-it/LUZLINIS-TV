package com.luzlinis.tv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale
import javax.net.ssl.SSLException

/** En qué punto está el apartado «Actualizar». */
internal enum class FaseActualizacion { REPOSO, COMPROBANDO, AL_DIA, HAY_NUEVA, INSTALANDO, ERROR }

@Immutable
internal data class EstadoActualizacion(
    val fase: FaseActualizacion = FaseActualizacion.REPOSO,
    /** Versión que hay instalada en esta TV (por ejemplo «0.3.120»). */
    val versionInstalada: String = "",
    /** Versión que hay publicada en el repositorio. */
    val versionNueva: String = "",
    /** Un aviso o el motivo de un error, para enseñárselo a la persona. */
    val mensaje: String = "",
)

/** Un error con un texto pensado para leerlo en la TV. */
private class ErrorActualizacion(mensaje: String) : Exception(mensaje)

private class VersionApp(val codigo: Long, val nombre: String)

/**
 * Apartado «Actualizar»: LUZLINIS se actualiza a sí mismo, instalándose encima de la versión que ya hay,
 * sin desinstalar nada ni volver a bajarlo con Downloader.
 *
 *  1. Descarga la última versión publicada (el mismo archivo que se baja con Downloader) y mira su número de versión.
 *  2. Si es más nueva que la instalada, la persona pulsa «Instalar ahora» y Android pide su confirmación.
 *  3. Android instala encima (se conservan los ajustes y los fondos) y la app se cierra; hay que abrirla de nuevo.
 *
 * Seguridad: solo se descarga por HTTPS de GitHub, se comprueba que el archivo es LUZLINIS y que lleva la misma firma
 * que la app instalada, y nada se instala sin que la persona lo confirme en la pantalla de Android. No se comprueba
 * nada por su cuenta: solo cuando se abre el apartado. Android obliga además a que la persona dé un permiso
 * («Instalar apps desconocidas») una sola vez.
 */
internal object Actualizador {
    private const val TAG = "LuzActualizar"
    private const val URL_APK = "https://github.com/segundoalmanza-ship-it/LUZLINIS-TV/releases/download/latest/LUZLINIS-TV.apk"
    private const val CARPETA = "actualizacion"
    private const val ARCHIVO = "LUZLINIS-TV.apk"
    private const val ACCION_RESULTADO = "com.luzlinis.tv.RESULTADO_INSTALACION"
    private const val MAX_BYTES = 60L * 1024L * 1024L
    private const val MIN_BYTES = 100_000L
    private const val MAX_SALTOS = 5
    private const val ESPERA_INSTALACION_MS = 90_000L

    /** Lo que enseña el panel. Se conserva mientras la app siga abierta, aunque se cierre el panel o se vaya a Ajustes. */
    var estado by mutableStateOf(EstadoActualizacion())
        private set

    /** Porcentaje de la descarga (-1 si no se sabe). */
    var progreso by mutableIntStateOf(-1)
        private set

    // El trabajo no depende de la pantalla: si la actividad se vuelve a crear a mitad, sigue y el panel lo enseña igual.
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var sesion = -1
    private var instalandoDesde = 0L

    // ---------------------------------------------------------------- permiso para instalar

    /** ¿Android deja a LUZLINIS instalar apps? (el permiso «Instalar apps desconocidas», que se da una sola vez). */
    fun puedeInstalar(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return true
        return try {
            c.packageManager.canRequestPackageInstalls()
        } catch (e: Exception) {
            false
        }
    }

    /** Abre la pantalla de Ajustes donde se da ese permiso. Si la TV no la tiene, abre la de seguridad. */
    fun abrirPermiso(c: Context): Boolean {
        val intentos = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= 26) {
            intentos.add(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")))
            intentos.add(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
        }
        intentos.add(Intent(Settings.ACTION_SECURITY_SETTINGS))
        for (intento in intentos) {
            try {
                c.startActivity(intento.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Log.i(TAG, "se abrió: ${intento.action}")
                return true
            } catch (e: Exception) {
                Log.i(TAG, "no se pudo abrir ${intento.action}: ${e.javaClass.simpleName}")
            }
        }
        return false
    }

    // ---------------------------------------------------------------- comprobar

    /** Al abrir el panel: se busca la última versión, salvo que ya se esté haciendo o ya haya una lista para instalar. */
    fun alAbrirPanel(c: Context) {
        when (estado.fase) {
            FaseActualizacion.REPOSO, FaseActualizacion.AL_DIA, FaseActualizacion.ERROR -> comprobar(c)
            FaseActualizacion.INSTALANDO -> {
                // Android no contestó (se cerró su ventana sin elegir): después de un rato se puede volver a intentar.
                if (System.currentTimeMillis() - instalandoDesde > ESPERA_INSTALACION_MS) {
                    estado = estado.copy(
                        fase = FaseActualizacion.HAY_NUEVA,
                        mensaje = "La instalación no llegó a terminar. Puedes volver a intentarlo.",
                    )
                }
            }
            FaseActualizacion.COMPROBANDO, FaseActualizacion.HAY_NUEVA -> Unit
        }
    }

    /** Descarga la última versión publicada y la compara con la instalada. */
    fun comprobar(c: Context) {
        val app = c.applicationContext
        val fase = estado.fase
        if (fase == FaseActualizacion.COMPROBANDO || fase == FaseActualizacion.INSTALANDO) return
        val instalada = versionInstalada(app)
        progreso = -1
        estado = EstadoActualizacion(fase = FaseActualizacion.COMPROBANDO, versionInstalada = instalada.nombre)
        Log.i(TAG, "comprobando: instalada=${instalada.nombre} (${instalada.codigo})")
        ambito.launch {
            estado = try {
                val publicada = withContext(Dispatchers.IO) { descargarYAnalizar(app, instalada) }
                val hayNueva = publicada.codigo > instalada.codigo
                val veredicto = if (hayNueva) "hay-version-nueva" else "al-dia"
                Log.i(TAG, "publicada=${publicada.nombre} (${publicada.codigo}) instalada=${instalada.nombre} (${instalada.codigo}) -> $veredicto")
                EstadoActualizacion(
                    fase = if (hayNueva) FaseActualizacion.HAY_NUEVA else FaseActualizacion.AL_DIA,
                    versionInstalada = instalada.nombre,
                    versionNueva = publicada.nombre,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "no se pudo comprobar: ${e.javaClass.simpleName}: ${e.message}")
                EstadoActualizacion(fase = FaseActualizacion.ERROR, versionInstalada = instalada.nombre, mensaje = textoDeError(e))
            }
            progreso = -1
        }
    }

    private fun textoDeError(e: Exception): String = when (e) {
        is ErrorActualizacion -> e.message ?: "No se pudo comprobar la actualización."
        is UnknownHostException -> "No hay conexión con GitHub. Mira que la TV tenga internet."
        is SocketTimeoutException -> "GitHub tardó demasiado en responder. Prueba otra vez."
        is SSLException -> "No se pudo hacer una conexión segura con GitHub. Mira que la fecha y la hora de la TV estén bien."
        is IOException -> "Se cortó la descarga (${e.javaClass.simpleName}). Prueba otra vez."
        else -> "No se pudo comprobar la actualización (${e.javaClass.simpleName})."
    }

    /** Fuera del hilo principal: baja el archivo, comprueba que es LUZLINIS bien firmado y devuelve su versión. */
    private fun descargarYAnalizar(app: Context, instalada: VersionApp): VersionApp {
        val archivo = descargar(app, instalada.nombre)
        val info = leerArchivo(app.packageManager, archivo.path)
        if (info == null) {
            archivo.delete()
            throw ErrorActualizacion("El archivo descargado no es una app válida.")
        }
        if (info.packageName != app.packageName) {
            archivo.delete()
            throw ErrorActualizacion("El archivo descargado no es LUZLINIS.")
        }
        // Misma firma que la app instalada: si no coincide, Android tampoco la dejaría instalar encima.
        val firmasArchivo = firmasDe(info)
        val firmasInstalada = firmasDe(infoInstalada(app, flagsFirmas()))
        if (!firmasArchivo.isNullOrEmpty() && !firmasInstalada.isNullOrEmpty() && firmasArchivo != firmasInstalada) {
            archivo.delete()
            throw ErrorActualizacion("La versión descargada lleva otra firma que la instalada: no se puede instalar encima.")
        }
        return VersionApp(codigoDe(info), info.versionName ?: "?")
    }

    /**
     * Descarga el APK publicado a la carpeta temporal de la app. Solo HTTPS, solo servidores de GitHub
     * (las redirecciones se siguen a mano y se comprueba cada destino).
     */
    private fun descargar(app: Context, versionActual: String): File {
        val carpeta = File(app.cacheDir, CARPETA)
        carpeta.deleteRecursively()
        if (!carpeta.mkdirs() && !carpeta.isDirectory) throw ErrorActualizacion("No se pudo preparar una carpeta para la descarga.")
        val parcial = File(carpeta, "$ARCHIVO.part")
        val definitivo = File(carpeta, ARCHIVO)
        var url = URL(URL_APK)
        for (salto in 0..MAX_SALTOS) {
            val con = url.openConnection() as HttpURLConnection
            try {
                con.instanceFollowRedirects = false
                con.connectTimeout = 10_000
                con.readTimeout = 20_000
                con.useCaches = false
                con.setRequestProperty("User-Agent", "LUZLINIS-TV/$versionActual")
                con.setRequestProperty("Accept-Encoding", "identity")
                val codigo = con.responseCode
                if (codigo in 300..399) {
                    val destino = con.getHeaderField("Location") ?: throw ErrorActualizacion("GitHub mandó a otro sitio sin decir a cuál.")
                    val siguiente = URL(url, destino)
                    if (!servidorPermitido(siguiente)) throw ErrorActualizacion("La descarga apuntaba a un servidor que no es de GitHub: no se usa.")
                    Log.i(TAG, "redirección $salto -> ${siguiente.host}")
                    url = siguiente
                    continue
                }
                if (codigo == 404) throw ErrorActualizacion("Todavía no hay ninguna versión publicada en GitHub.")
                if (codigo != 200) throw ErrorActualizacion("GitHub respondió con el código $codigo.")
                val total = con.getHeaderField("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                if (total > MAX_BYTES) throw ErrorActualizacion("El archivo de la versión nueva es demasiado grande.")
                var leidos = 0L
                var ultimoPorcentaje = -1
                con.inputStream.use { entrada ->
                    parcial.outputStream().use { salida ->
                        val bloque = ByteArray(32 * 1024)
                        while (true) {
                            val n = entrada.read(bloque)
                            if (n < 0) break
                            leidos += n
                            if (leidos > MAX_BYTES) throw ErrorActualizacion("El archivo de la versión nueva es demasiado grande.")
                            salida.write(bloque, 0, n)
                            if (total > 0) {
                                val p = (leidos * 100 / total).toInt()
                                if (p != ultimoPorcentaje) {
                                    ultimoPorcentaje = p
                                    progreso = p
                                }
                            }
                        }
                    }
                }
                if (total >= 0 && leidos != total) throw ErrorActualizacion("La descarga quedó a medias ($leidos de $total bytes).")
                if (leidos < MIN_BYTES) throw ErrorActualizacion("El archivo descargado es demasiado pequeño para ser LUZLINIS.")
                if (!parcial.renameTo(definitivo)) throw ErrorActualizacion("No se pudo guardar el archivo descargado.")
                Log.i(TAG, "descargado: $leidos bytes")
                return definitivo
            } finally {
                con.disconnect()
            }
        }
        throw ErrorActualizacion("GitHub redirigió la descarga demasiadas veces.")
    }

    private fun servidorPermitido(u: URL): Boolean {
        if (u.protocol != "https") return false
        val servidor = u.host.lowercase(Locale.ROOT)
        return servidor == "github.com" || servidor.endsWith(".github.com") || servidor.endsWith(".githubusercontent.com")
    }

    // ---------------------------------------------------------------- instalar

    /** Instala encima de la versión actual el archivo ya descargado. Android pedirá confirmación. */
    fun instalar(c: Context) {
        val app = c.applicationContext
        val actual = estado
        if (actual.fase != FaseActualizacion.HAY_NUEVA && actual.fase != FaseActualizacion.INSTALANDO) return
        val archivo = archivoDescargado(app)
        if (archivo == null) {
            estado = actual.copy(
                fase = FaseActualizacion.ERROR,
                mensaje = "Ya no está el archivo descargado. Busca otra vez la actualización.",
            )
            return
        }
        estado = actual.copy(fase = FaseActualizacion.INSTALANDO, mensaje = "")
        instalandoDesde = System.currentTimeMillis()
        ambito.launch {
            try {
                withContext(Dispatchers.IO) { lanzarInstalacion(app, archivo) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "no se pudo empezar la instalación: ${e.javaClass.simpleName}: ${e.message}")
                estado = estado.copy(
                    fase = FaseActualizacion.HAY_NUEVA,
                    mensaje = "No se pudo empezar la instalación (${e.javaClass.simpleName}). Prueba otra vez.",
                )
            }
        }
    }

    private fun archivoDescargado(app: Context): File? {
        val archivo = File(File(app.cacheDir, CARPETA), ARCHIVO)
        return if (archivo.isFile && archivo.length() > 0L) archivo else null
    }

    /** Fuera del hilo principal: abre una sesión del instalador de Android, le pasa el archivo y pide instalarlo. */
    private fun lanzarInstalacion(app: Context, archivo: File) {
        val instalador = app.packageManager.packageInstaller
        // Si quedó una sesión anterior sin terminar, se descarta.
        val anterior = sesion
        if (anterior >= 0) runCatching { instalador.abandonSession(anterior) }
        val parametros = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        parametros.setAppPackageName(app.packageName)
        parametros.setSize(archivo.length())
        val id = instalador.createSession(parametros)
        sesion = id
        Log.i(TAG, "sesión de instalación $id (${archivo.length()} bytes)")
        try {
            instalador.openSession(id).use { s ->
                archivo.inputStream().use { entrada ->
                    s.openWrite(ARCHIVO, 0L, archivo.length()).use { salida ->
                        entrada.copyTo(salida)
                        s.fsync(salida)
                    }
                }
                val aviso = Intent(app, ResultadoInstalacion::class.java).setAction(ACCION_RESULTADO)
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

    /** Lo que Android contesta tras pedirle la instalación (llega al receptor del manifiesto). */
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
                    terminarConFallo(app, "Android no mostró su ventana de confirmación.", reintentable = true)
                    return
                }
                try {
                    app.startActivity(confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    Log.i(TAG, "se abrió la ventana de confirmación de Android")
                } catch (e: Exception) {
                    Log.w(TAG, "no se pudo abrir la ventana de confirmación: ${e.javaClass.simpleName}")
                    terminarConFallo(app, "No se pudo abrir la ventana de confirmación de Android.", reintentable = true)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                // Normalmente Android cierra la app al instalar encima y esto no se llega a ver; si llega, ya está.
                sesion = -1
                val ahora = versionInstalada(app)
                estado = EstadoActualizacion(fase = FaseActualizacion.AL_DIA, versionInstalada = ahora.nombre, versionNueva = ahora.nombre)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED ->
                terminarConFallo(app, "Cancelaste la instalación. Puedes volver a intentarlo.", reintentable = true)
            PackageInstaller.STATUS_FAILURE_BLOCKED ->
                terminarConFallo(app, "Android bloqueó la instalación. Mira el permiso «Instalar apps desconocidas» de LUZLINIS" + sufijo(detalle), reintentable = true)
            PackageInstaller.STATUS_FAILURE_STORAGE ->
                terminarConFallo(app, "No hay espacio suficiente en la TV para instalar" + sufijo(detalle), reintentable = true)
            PackageInstaller.STATUS_FAILURE_CONFLICT ->
                terminarConFallo(app, "La versión nueva choca con la instalada (otra firma)" + sufijo(detalle), reintentable = false)
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                terminarConFallo(app, "La versión nueva no es compatible con esta TV" + sufijo(detalle), reintentable = false)
            PackageInstaller.STATUS_FAILURE_INVALID ->
                terminarConFallo(app, "Android dice que el archivo descargado no es válido" + sufijo(detalle), reintentable = false)
            else ->
                terminarConFallo(app, "Android no pudo instalar la actualización" + sufijo(detalle), reintentable = false)
        }
    }

    private fun sufijo(detalle: String?): String = if (detalle.isNullOrBlank()) "." else " ($detalle)."

    /** Si el archivo sigue ahí y el fallo se puede arreglar con otro intento, se vuelve a ofrecer «Instalar ahora». */
    private fun terminarConFallo(app: Context, texto: String, reintentable: Boolean) {
        sesion = -1
        val actual = estado
        estado = if (reintentable && actual.versionNueva.isNotEmpty() && archivoDescargado(app) != null) {
            actual.copy(fase = FaseActualizacion.HAY_NUEVA, mensaje = texto)
        } else {
            actual.copy(fase = FaseActualizacion.ERROR, mensaje = texto)
        }
    }

    @Suppress("DEPRECATION")
    private fun intentDeConfirmacion(intento: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) {
            intento.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intento.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        }

    // ---------------------------------------------------------------- versiones y firmas

    /** La versión instalada, lista para enseñarla en pantalla («v0.3.38»); vacía si Android no la da. */
    fun versionParaMostrar(app: Context): String {
        val nombre = versionInstalada(app).nombre.trim()
        return if (nombre.isEmpty() || nombre == "?") "" else "v$nombre"
    }

    private fun versionInstalada(app: Context): VersionApp {
        val info = infoInstalada(app, 0)
        return if (info != null) VersionApp(codigoDe(info), info.versionName ?: "?") else VersionApp(0L, "?")
    }

    @Suppress("DEPRECATION")
    private fun flagsFirmas(): Int =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun infoInstalada(app: Context, flags: Int): PackageInfo? = try {
        app.packageManager.getPackageInfo(app.packageName, flags)
    } catch (e: Exception) {
        null
    }

    @Suppress("DEPRECATION")
    private fun leerArchivo(pm: PackageManager, ruta: String): PackageInfo? = try {
        pm.getPackageArchiveInfo(ruta, flagsFirmas())
    } catch (e: Exception) {
        null
    }

    @Suppress("DEPRECATION")
    private fun codigoDe(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun firmasDe(info: PackageInfo?): Set<Signature>? {
        if (info == null) return null
        if (Build.VERSION.SDK_INT >= 28) {
            val firmas = info.signingInfo?.apkContentsSigners ?: return null
            return firmas.toSet()
        }
        return info.signatures?.toSet()
    }
}

/** Recibe el resultado de la instalación. Lo manda Android al «PendingIntent» de la sesión; ninguna otra app puede. */
class ResultadoInstalacion : BroadcastReceiver() {
    override fun onReceive(contexto: Context, intento: Intent) {
        Actualizador.alRecibirResultado(contexto.applicationContext, intento)
    }
}
