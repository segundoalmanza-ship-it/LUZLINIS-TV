package com.luzlinis.tv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

/** Cómo está un puerto HDMI según la TV. */
internal enum class EstadoHdmi { CONECTADA, EN_ESPERA, SIN_SENAL }

/**
 * Un puerto HDMI de la TV.
 * [id] es el identificador que da el sistema (sirve para abrirlo); [detalle] es lo que hay enchufado si la TV lo sabe
 * (por ejemplo el nombre que da una consola o un decodificador por CEC), o el nombre original si la persona lo renombró.
 */
internal data class EntradaHdmi(
    val id: String,
    val nombre: String,
    val detalle: String?,
    val estado: EstadoHdmi,
    val orden: Int,
)

/** Lee las entradas HDMI de la TV, las vigila y las abre. No necesita ningún permiso. */
internal object EntradasHdmi {

    private const val ETIQUETA = "LuzHdmi"

    private var ultimoRegistro = ""

    private fun servicioTv(contexto: Context): TvInputManager? = try {
        contexto.applicationContext.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
    } catch (e: Exception) {
        null
    }

    private fun etiquetaDe(info: TvInputInfo, contexto: Context): String = try {
        info.loadLabel(contexto)?.toString()?.trim().orEmpty()
    } catch (e: Exception) {
        ""
    }

    /** El nombre que la persona le puso a la entrada en los ajustes de la TV, si lo hay (Android 7 en adelante). */
    private fun etiquetaPropia(info: TvInputInfo, contexto: Context): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                info.loadCustomLabel(contexto)?.toString()?.trim().orEmpty()
            } catch (e: Exception) {
                ""
            }
        } else {
            ""
        }

    private fun esHdmi(info: TvInputInfo, contexto: Context): Boolean {
        if (info.type == TvInputInfo.TYPE_HDMI) return true
        // Algunas TV no marcan bien el tipo: una entrada directa (sin sintonizador) que se llama HDMI también cuenta.
        return info.isPassthroughInput && etiquetaDe(info, contexto).contains("hdmi", ignoreCase = true)
    }

    private fun estadoDe(gestor: TvInputManager, ids: List<String>): EstadoHdmi {
        var mejor = EstadoHdmi.SIN_SENAL
        for (id in ids) {
            val estado = try {
                gestor.getInputState(id)
            } catch (e: Exception) {
                TvInputManager.INPUT_STATE_DISCONNECTED
            }
            when (estado) {
                TvInputManager.INPUT_STATE_CONNECTED -> return EstadoHdmi.CONECTADA
                TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> mejor = EstadoHdmi.EN_ESPERA
            }
        }
        return mejor
    }

    /** El primer número que aparece en el nombre («HDMI 2» → 2): así los puertos salen en su orden natural. */
    private fun numeroDe(texto: String): Int? {
        val digitos = texto.dropWhile { !it.isDigit() }.takeWhile { it.isDigit() }
        return digitos.toIntOrNull()
    }

    /** Todos los puertos HDMI que la TV dice tener. Una lista vacía significa que no los informa (o que no es una TV). */
    fun leer(contexto: Context): List<EntradaHdmi> {
        val gestor = servicioTv(contexto) ?: return emptyList()
        val todas = try {
            gestor.tvInputList
        } catch (e: Exception) {
            Log.w(ETIQUETA, "no se pudo leer la lista de entradas: ${e.javaClass.simpleName}")
            return emptyList()
        }
        val hdmi = todas.filter { esHdmi(it, contexto) }
        val ids = hdmi.map { it.id }.toSet()

        // Un aparato conectado por CEC aparece como una entrada «hija» del puerto: se junta con su puerto.
        val puertos = hdmi.filter { info ->
            val padre = info.parentId
            padre == null || padre !in ids
        }

        val lista = puertos.mapIndexed { i, info ->
            val hijos = hdmi.filter { it.parentId == info.id }
            val defecto = etiquetaDe(info, contexto)
            val propia = etiquetaPropia(info, contexto).takeIf { it.isNotBlank() && !it.equals(defecto, ignoreCase = true) }
            val aparatos = hijos.map { hijo ->
                etiquetaPropia(hijo, contexto).ifBlank { etiquetaDe(hijo, contexto) }
            }.filter { it.isNotBlank() }.distinct()
            val detalle = when {
                aparatos.isNotEmpty() -> aparatos.take(2).joinToString(" · ")
                propia != null && defecto.isNotBlank() -> defecto
                else -> null
            }
            EntradaHdmi(
                id = info.id,
                nombre = propia ?: defecto.ifBlank { "HDMI ${i + 1}" },
                detalle = detalle,
                estado = estadoDe(gestor, listOf(info.id) + hijos.map { it.id }),
                orden = numeroDe(defecto) ?: (1_000 + i),
            )
        }.sortedBy { it.orden }

        val registro = "tv=${todas.size} hdmi=${lista.size} " +
            lista.joinToString(" ") { "[${it.id} «${it.nombre}» ${it.estado}${it.detalle?.let { d -> " ($d)" } ?: ""}]" }
        if (registro != ultimoRegistro) {
            ultimoRegistro = registro
            Log.i(ETIQUETA, registro)
            Log.i(ETIQUETA, "tipos=" + todas.joinToString(",") { "${it.type}${if (it.isPassthroughInput) "p" else ""}" })
        }
        return lista
    }

    /**
     * Vigila las entradas mientras la pantalla está a la vista: cada vez que la TV avisa de un cambio (se enchufa o se
     * apaga un aparato, se renombra una entrada…) entrega la lista nueva en [alCambiar]. Termina solo al cancelarse.
     */
    suspend fun vigilar(contexto: Context, alCambiar: (List<EntradaHdmi>) -> Unit) {
        val gestor = servicioTv(contexto)
        if (gestor == null) {
            alCambiar(emptyList())
            return
        }
        val avisos = Channel<Unit>(Channel.CONFLATED)
        val callback = object : TvInputManager.TvInputCallback() {
            override fun onInputStateChanged(inputId: String, state: Int) {
                avisos.trySend(Unit)
            }

            override fun onInputAdded(inputId: String) {
                avisos.trySend(Unit)
            }

            override fun onInputRemoved(inputId: String) {
                avisos.trySend(Unit)
            }

            override fun onInputUpdated(inputId: String) {
                avisos.trySend(Unit)
            }
        }
        try {
            gestor.registerCallback(callback, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            Log.w(ETIQUETA, "no se pudo vigilar las entradas: ${e.javaClass.simpleName}")
        }
        try {
            while (true) {
                alCambiar(leer(contexto))
                avisos.receive()
                delay(300) // la TV suele avisar varias veces seguidas: se espera a que se calme
            }
        } finally {
            try {
                gestor.unregisterCallback(callback)
            } catch (e: Exception) {
                // ya estaba suelto
            }
        }
    }

    /** Cambia la TV a esa entrada, como hacen los inicios de Android TV. Devuelve false si nadie en la TV sabe abrirla. */
    fun abrir(contexto: Context, entrada: EntradaHdmi): Boolean {
        val intento = Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(entrada.id))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            contexto.startActivity(intento)
            Log.i(ETIQUETA, "abierta ${entrada.id} «${entrada.nombre}»")
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(ETIQUETA, "ninguna app de la TV abre ${entrada.id}")
            false
        } catch (e: Exception) {
            Log.w(ETIQUETA, "no se pudo abrir ${entrada.id}: ${e.javaClass.simpleName}")
            false
        }
    }

    // ------------------------------------------------------------------ solo para las pruebas en el emulador

    private fun esEmulador(): Boolean =
        Build.FINGERPRINT.startsWith("generic") ||
            Build.FINGERPRINT.contains("emulator") ||
            Build.HARDWARE.contains("ranchu") ||
            Build.HARDWARE.contains("goldfish") ||
            Build.MODEL.contains("Android SDK built for") ||
            Build.MODEL.contains("sdk_google")

    /**
     * El emulador no trae puertos HDMI. Para poder probar la fila, solo en un emulador (nunca en una TV de verdad)
     * se pueden inventar puertos con `--es hdmi_prueba "HDMI 1=conectada=Consola;HDMI 2=espera;HDMI 3=sin"`.
     * Devuelve null si no hay nada que inventar.
     */
    fun deTextoDePrueba(texto: String?): List<EntradaHdmi>? {
        if (texto.isNullOrBlank() || !esEmulador()) return null
        val lista = texto.split(';').mapIndexedNotNull { i, parte ->
            val campos = parte.split('=').map { it.trim() }
            val nombre = campos.getOrNull(0).orEmpty()
            if (nombre.isEmpty()) return@mapIndexedNotNull null
            val estado = when (campos.getOrNull(1)?.lowercase()) {
                "conectada" -> EstadoHdmi.CONECTADA
                "espera" -> EstadoHdmi.EN_ESPERA
                else -> EstadoHdmi.SIN_SENAL
            }
            EntradaHdmi(
                id = "prueba/HW${i + 1}",
                nombre = nombre,
                detalle = campos.getOrNull(2)?.takeIf { it.isNotEmpty() },
                estado = estado,
                orden = i,
            )
        }
        Log.i(ETIQUETA, "entradas de prueba: ${lista.size}")
        return lista
    }
}
