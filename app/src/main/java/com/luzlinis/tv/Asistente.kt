package com.luzlinis.tv

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.speech.RecognizerIntent
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * Sigue si la ventana de LUZLINIS tiene el foco. Es la única forma de saber si algo que se lanzó (el asistente de voz)
 * llegó a verse: si se abre, esta pantalla pierde el foco y no lo recupera; si no se ve nada, nunca lo pierde.
 */
internal class SeguimientoFoco {
    @Volatile
    var tieneFoco = true
        private set

    /** true si el foco se perdió alguna vez desde la última llamada a [reiniciar]. */
    @Volatile
    var perdidoDesdeReinicio = false
        private set

    fun cambio(hasFocus: Boolean) {
        tieneFoco = hasFocus
        if (!hasFocus) perdidoDesdeReinicio = true
    }

    fun reiniciar() {
        perdidoDesdeReinicio = false
    }
}

/** Lo que salió al intentar abrir el asistente, una línea por intento (se enseña si ninguno funcionó). */
internal class AvisoAsistente(val lineas: List<String>)

/**
 * El botón de Gemini. Cada TV llama al asistente de una forma, y en muchas una app no puede llamarlo: la pulsación del
 * botón del micrófono del mando la gestiona el sistema. Por eso aquí no basta con lanzar un intento y darlo por bueno:
 * se prueban varias formas, de la más a la menos directa, y tras cada una se comprueba si de verdad se vio algo
 * (si esta pantalla cedió el foco y no lo recuperó enseguida). Si ninguna funciona, sale un aviso en pantalla que dice
 * qué se probó y qué hacer, para que el botón nunca se quede mudo.
 */
internal object Asistente {
    private const val TAG = "LuzGemini"
    private const val GEMINI = "com.google.android.apps.bard"
    private const val APP_GOOGLE_TV = "com.google.android.katniss"

    private const val PASO_MS = 100L
    private const val ESPERA_FOCO_MS = 1_500L // hasta que esta pantalla vuelva a tener el foco, antes de cada intento
    private const val ESPERA_VER_MS = 2_500L // hasta que algo se lleve el foco tras lanzarlo
    private const val ESPERA_QUEDARSE_MS = 1_200L // cuánto tiene que seguir delante para darlo por abierto

    /** Hay un aviso en pantalla (null = no). Lo dibuja el inicio. */
    var aviso by mutableStateOf<AvisoAsistente?>(null)
        private set

    private var enCurso = false

    fun cerrarAviso() {
        aviso = null
    }

    private enum class Salida(val texto: String) {
        SE_VIO("se abrió"),
        SE_CERRO("se abrió y se cerró enseguida"),
        NO_SE_VIO("no se vio nada"),
        NO_EXISTE("no existe en esta TV"),
        BLOQUEADO("la TV no lo permite"),
        FALLO("falló"),
    }

    private class Candidato(val nombre: String, val intento: Intent)

    private fun candidatos(a: Activity, mando: Int): List<Candidato> {
        val pm = a.packageManager
        val lista = ArrayList<Candidato>()
        val directo = pm.getLeanbackLaunchIntentForPackage(GEMINI) ?: pm.getLaunchIntentForPackage(GEMINI)
        if (directo != null) lista.add(Candidato("app Gemini", directo))
        // El asistente de la TV necesita saber desde qué mando se pidió para oír el micrófono de ese mando.
        val asistente = Intent(Intent.ACTION_ASSIST)
        if (Build.VERSION.SDK_INT >= 24 && mando >= 0) asistente.putExtra(Intent.EXTRA_ASSIST_INPUT_DEVICE_ID, mando)
        lista.add(Candidato("asistente", asistente))
        // La app de Google de la TV (la que hace de asistente) pedida por su nombre, por si hay varias que contestan.
        lista.add(Candidato("asistente de la app Google", Intent(asistente).setPackage(APP_GOOGLE_TV)))
        lista.add(Candidato("asistente de voz", Intent("android.intent.action.VOICE_ASSIST")))
        lista.add(Candidato("búsqueda larga", Intent(Intent.ACTION_SEARCH_LONG_PRESS)))
        lista.add(Candidato("búsqueda por voz", Intent(RecognizerIntent.ACTION_WEB_SEARCH)))
        lista.add(Candidato("órdenes de voz", Intent(Intent.ACTION_VOICE_COMMAND)))
        return lista
    }

    /** Para el aviso: qué pantalla contestaría a este intento (solo informa; el intento se hace igual). */
    private fun destinoDe(a: Activity, intento: Intent): String = try {
        val info = a.packageManager.resolveActivity(intento, 0)?.activityInfo
        when {
            info == null -> "sin pantalla"
            info.packageName == "android" -> "varias"
            else -> ComponentName(info.packageName, info.name).flattenToShortString().removePrefix("com.google.android.")
        }
    } catch (e: Exception) {
        "?"
    }

    /**
     * Prueba los intentos uno a uno hasta que uno se vea. Si ninguno, deja un [aviso]. No hace nada si ya hay uno en marcha
     * (por ejemplo, si se pulsa el botón dos veces seguidas).
     */
    suspend fun abrir(a: Activity, foco: SeguimientoFoco, mando: Int) {
        if (enCurso) return
        enCurso = true
        aviso = null
        try {
            Toast.makeText(a, "Abriendo el asistente…", Toast.LENGTH_SHORT).show()
            val relato = ArrayList<String>()
            for (candidato in candidatos(a, mando)) {
                val destino = destinoDe(a, candidato.intento)
                val salida = probar(a, foco, candidato.intento)
                Log.i(TAG, "intento: ${candidato.nombre} → $destino: ${salida.texto}")
                if (salida == Salida.SE_VIO) {
                    Log.i(TAG, "se abrió: ${candidato.nombre} (mando=$mando)")
                    return
                }
                relato.add("${candidato.nombre} ($destino): ${salida.texto}")
            }
            Log.w(TAG, "ningún asistente respondió")
            aviso = AvisoAsistente(relato)
        } finally {
            enCurso = false
        }
    }

    private suspend fun probar(a: Activity, foco: SeguimientoFoco, intento: Intent): Salida {
        // Si el intento anterior dejó algo delante, se espera a que esta pantalla vuelva a tener el foco.
        var esperado = 0L
        while (!foco.tieneFoco && esperado < ESPERA_FOCO_MS) {
            delay(PASO_MS)
            esperado += PASO_MS
        }
        foco.reiniciar()
        try {
            a.startActivity(intento.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            return Salida.NO_EXISTE
        } catch (e: SecurityException) {
            return Salida.BLOQUEADO
        } catch (e: Exception) {
            Log.i(TAG, "no se pudo lanzar: ${e.javaClass.simpleName}")
            return Salida.FALLO
        }
        var visto = 0L
        while (!foco.perdidoDesdeReinicio && visto < ESPERA_VER_MS) {
            delay(PASO_MS)
            visto += PASO_MS
        }
        if (!foco.perdidoDesdeReinicio) return Salida.NO_SE_VIO
        delay(ESPERA_QUEDARSE_MS)
        return if (foco.tieneFoco) Salida.SE_CERRO else Salida.SE_VIO
    }
}
